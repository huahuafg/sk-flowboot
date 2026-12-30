package com.sk.boot.support.print.service;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import cn.idev.excel.ExcelWriter;
import cn.idev.excel.FastExcel;
import cn.idev.excel.write.metadata.WriteSheet;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.file.model.dto.BizAttachmentBindDTO;
import com.sk.boot.support.file.model.entity.SysFileObject;
import com.sk.boot.support.file.model.entity.SysFileVersion;
import com.sk.boot.support.file.model.vo.FileVersionVO;
import com.sk.boot.support.file.security.FileSecurityValidator;
import com.sk.boot.support.file.service.BizAttachmentService;
import com.sk.boot.support.file.service.FileCenterService;
import com.sk.boot.support.file.spi.BizAttachmentHandlerRegistry;
import com.sk.boot.support.file.spi.StorageProvider;
import com.sk.boot.support.file.spi.StorageProviderRouter;
import com.sk.boot.support.print.model.dto.PrintExecuteDTO;
import com.sk.boot.support.print.model.entity.SysPrintTemplate;
import com.sk.boot.support.print.spi.PrintDataProvider;
import com.sk.boot.support.print.spi.PrintDataProviderRegistry;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.velocity.VelocityContext;
import org.apache.velocity.app.VelocityEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 统一打印与套打渲染归档引擎
 *
 * <p>安全与能力基线：
 * <ul>
 *   <li>Velocity 启用 {@code SecureUberspector} + 危险类/包黑名单 + {@code EscapeHtmlReference} 防 SSTI(RCE) 与 XSS；</li>
 *   <li>OpenHTMLToPDF 禁用外部协议 URI（仅白名单放行内嵌 {@code data:image/}）防 SSRF 与本地文件读取；</li>
 *   <li>内置开源 NotoSansSC TTF 字体解决中文 PDF 渲染，并支持自定义字体路径覆盖；</li>
 *   <li>集成 ZXing 生成防伪验真二维码 PNG Data URI；</li>
 *   <li>支持 Excel 模板填充输出 XLSX 或转 PDF；归档通过临时文件流式写入文件中心，控制堆内存占用。</li>
 * </ul>
 *
 * @author sk
 */
@Slf4j
@Service
public class PrintEngineService {

    private static final String BUNDLED_CJK_FONT_RESOURCE = "/fonts/NotoSansSC.ttf";
    private static final Pattern DANGEROUS_VELOCITY_PATTERN = Pattern.compile(
            "(?i)(\\.class\\b|getClass\\s*\\(|forName\\s*\\(|java\\.lang\\.Runtime|ProcessBuilder|ClassLoader|getRuntime\\s*\\(|\\.exec\\s*\\()");

    private final PrintTemplateService templateService;
    private final PrintDataProviderRegistry dataProviderRegistry;
    private final FileCenterService fileCenterService;
    private final BizAttachmentService bizAttachmentService;
    private final StorageProviderRouter storageRouter;
    private final FileSecurityValidator securityValidator;
    private final BizAttachmentHandlerRegistry attachmentHandlerRegistry;

    @Value("${print.font-path:}")
    private String customFontPath = "";

    private final VelocityEngine velocityEngine = createVelocityEngine();

    @Autowired
    public PrintEngineService(PrintTemplateService templateService,
                              PrintDataProviderRegistry dataProviderRegistry,
                              FileCenterService fileCenterService,
                              BizAttachmentService bizAttachmentService,
                              StorageProviderRouter storageRouter,
                              FileSecurityValidator securityValidator,
                              BizAttachmentHandlerRegistry attachmentHandlerRegistry) {
        this.templateService = templateService;
        this.dataProviderRegistry = dataProviderRegistry;
        this.fileCenterService = fileCenterService;
        this.bizAttachmentService = bizAttachmentService;
        this.storageRouter = storageRouter;
        this.securityValidator = securityValidator;
        this.attachmentHandlerRegistry = attachmentHandlerRegistry;
    }

    /** 供纯单元测试构造使用 */
    public PrintEngineService(PrintTemplateService templateService,
                              PrintDataProviderRegistry dataProviderRegistry,
                              FileCenterService fileCenterService,
                              BizAttachmentService bizAttachmentService,
                              StorageProviderRouter storageRouter,
                              FileSecurityValidator securityValidator) {
        this(templateService, dataProviderRegistry, fileCenterService, bizAttachmentService,
                storageRouter, securityValidator, new BizAttachmentHandlerRegistry(Collections.emptyList()));
    }

    public void preview(PrintExecuteDTO dto, HttpServletResponse response) throws IOException {
        SysPrintTemplate template = templateService.getByCode(dto.getTemplateCode());
        PrintDataProvider.PrintDataResult data = loadBizData(template, dto);
        String fileBase = StrUtil.blankToDefault(data.getTitle(), template.getTemplateCode() + "_" + dto.getBizId());

        if ("EXCEL".equalsIgnoreCase(template.getEngineType())) {
            if ("pdf".equalsIgnoreCase(dto.getOutputFormat())) {
                response.setContentType("application/pdf");
                response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                        securityValidator.buildContentDisposition(fileBase + ".pdf", true));
                renderExcelToPdfStream(template, data, dto.getExtraParams(), response.getOutputStream());
                return;
            }
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    securityValidator.buildContentDisposition(fileBase + ".xlsx", false));
            renderExcelToStream(template, data, dto.getExtraParams(), response.getOutputStream());
            return;
        }

        String renderedHtml = renderHtml(template, data, dto.getExtraParams());
        if ("html".equalsIgnoreCase(dto.getOutputFormat())) {
            response.setContentType("text/html;charset=UTF-8");
            response.getWriter().write(renderedHtml);
            response.getWriter().flush();
            return;
        }

        response.setContentType("application/pdf");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                securityValidator.buildContentDisposition(fileBase + ".pdf", true));
        renderHtmlToPdfStream(renderedHtml, response.getOutputStream());
    }

    /**
     * 打印归档：通过临时文件流式落库文件中心（避免大报表 byte[] 驻留堆内存）并绑定业务附件
     */
    public FileVersionVO archive(PrintExecuteDTO dto) {
        SysPrintTemplate template = templateService.getByCode(dto.getTemplateCode());
        PrintDataProvider.PrintDataResult data = loadBizData(template, dto);
        String bizType = StrUtil.blankToDefault(dto.getBizType(), template.getBizType());
        String fileBase = StrUtil.blankToDefault(data.getTitle(), template.getTemplateCode() + "_" + dto.getBizId());

        boolean excelEngine = "EXCEL".equalsIgnoreCase(template.getEngineType());
        boolean excelAsPdf = excelEngine && "pdf".equalsIgnoreCase(dto.getOutputFormat());
        String ext = (excelEngine && !excelAsPdf) ? "xlsx" : "pdf";
        String fileName = fileBase + "." + ext;
        String mimeType = "xlsx".equals(ext)
                ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                : "application/pdf";

        Path tempFile = null;
        try {
            tempFile = Files.createTempFile("skboot-print-", "." + ext);
            try (OutputStream out = Files.newOutputStream(tempFile)) {
                if (excelEngine && !excelAsPdf) {
                    renderExcelToStream(template, data, dto.getExtraParams(), out);
                } else if (excelAsPdf) {
                    renderExcelToPdfStream(template, data, dto.getExtraParams(), out);
                } else {
                    String html = renderHtml(template, data, dto.getExtraParams());
                    renderHtmlToPdfStream(html, out);
                }
            }

            long size = Files.size(tempFile);
            FileVersionVO saved;
            try (InputStream in = Files.newInputStream(tempFile)) {
                saved = fileCenterService.saveFromStream(
                        null, in, size, fileName, mimeType, "PRINT",
                        "打印归档（模板：" + template.getTemplateCode() + "）", null);
            }

            if (StrUtil.isNotBlank(bizType) && dto.getBizId() != null) {
                BizAttachmentBindDTO bindDTO = new BizAttachmentBindDTO();
                bindDTO.setBizType(bizType);
                bindDTO.setBizId(dto.getBizId());
                bindDTO.setSlotKey("print_archive");
                bindDTO.setFileGroupIds(List.of(saved.getFileGroupId()));
                bizAttachmentService.bind(bindDTO);
            }
            return saved;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("打印归档失败: templateCode={}", template.getTemplateCode(), e);
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "打印归档失败: " + e.getMessage());
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * 渲染 HTML（启用 Velocity 安全沙箱与 HTML 转义，支持水印与 ZXing 二维码渲染）
     */
    public String renderHtml(SysPrintTemplate template,
                             PrintDataProvider.PrintDataResult data,
                             Map<String, Object> extraParams) {
        assertSafeVelocityExpression(template.getTemplateContent());
        assertSafeVelocityExpression(template.getWatermarkRule());
        assertSafeVelocityExpression(template.getQrCodeRule());

        VelocityContext ctx = buildVelocityContext(template, data, extraParams);
        StringWriter bodyWriter = new StringWriter();
        velocityEngine.evaluate(ctx, bodyWriter, StrUtil.blankToDefault(template.getTemplateCode(), "print"),
                StrUtil.blankToDefault(template.getTemplateContent(), ""));
        String body = bodyWriter.toString();

        // 若模板本身是完整 HTML 文档则直接返回；否则包装 @page 样式、水印层与防伪二维码
        if (body.toLowerCase(Locale.ROOT).contains("<html")) {
            return body;
        }
        return wrapXhtmlDocument(template, body, ctx);
    }

    private String wrapXhtmlDocument(SysPrintTemplate template, String body, VelocityContext ctx) {
        String pageRule = buildPageCssRule(template);
        String watermark = ctx.get("watermark") != null ? String.valueOf(ctx.get("watermark")) : "";
        String qrCodeDataUri = ctx.get("qrCodeDataUri") != null ? String.valueOf(ctx.get("qrCodeDataUri")) : "";
        String qrCodeText = ctx.get("qrCodeText") != null ? String.valueOf(ctx.get("qrCodeText")) : "";

        String watermarkHtml = StrUtil.isNotBlank(watermark)
                ? "<div class=\"sk-watermark\">" + escapeHtml(watermark) + "</div>"
                : "";
        String qrBlockHtml = "";
        if (StrUtil.isNotBlank(qrCodeDataUri) && !body.contains("data:image/png;base64,")) {
            qrBlockHtml = "<div class=\"sk-qrcode\">"
                    + "<img src=\"" + qrCodeDataUri + "\" alt=\"QR\" style=\"width:72px;height:72px;\"/>"
                    + "<div class=\"sk-qrcode-label\">" + escapeHtml(StrUtil.sub(qrCodeText, 0, 40)) + "</div>"
                    + "</div>";
        }
        return "<!DOCTYPE html><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><meta charset=\"UTF-8\"/>"
                + "<style>"
                + pageRule
                + "body { font-family: 'NotoSansSC', sans-serif; font-size: 12px; color: #222222; }"
                + "table { width: 100%; border-collapse: collapse; margin-top: 8px; }"
                + "th, td { border: 1px solid #333333; padding: 6px 8px; }"
                + ".sk-watermark { position: fixed; top: 45%; left: 18%; font-size: 26px; color: #dddddd; transform: rotate(-25deg); z-index: -1; }"
                + ".sk-qrcode { margin-top: 12px; text-align: right; }"
                + ".sk-qrcode-label { font-size: 9px; color: #666666; margin-top: 2px; }"
                + "</style></head><body>"
                + watermarkHtml
                + body
                + qrBlockHtml
                + "</body></html>";
    }

    /**
     * XHTML 转 PDF 流（强制禁用外部/本地文件协议防 SSRF，并注册内置中文 TrueType 字体）
     */
    public void renderHtmlToPdfStream(String xhtml, OutputStream out) {
        try {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            // 严格 URI 白名单：仅允许 data:image/* 内嵌图片，严禁 file://、http://、https:// 等外部访问（防 SSRF/LFI）
            builder.useUriResolver((baseUri, uri) -> {
                if (uri == null) {
                    return null;
                }
                String trimmed = uri.trim();
                String lower = trimmed.toLowerCase(Locale.ROOT);
                if (lower.startsWith("data:image/png;base64,")
                        || lower.startsWith("data:image/jpeg;base64,")
                        || lower.startsWith("data:image/gif;base64,")
                        || lower.startsWith("data:image/webp;base64,")) {
                    return trimmed;
                }
                log.warn("[打印安全] 拦截外部/非白名单资源 URI: {}", StrUtil.sub(trimmed, 0, 120));
                return null;
            });
            builder.withHtmlContent(xhtml, null);
            registerCjkFont(builder);
            builder.toStream(out);
            builder.run();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("HTML 转 PDF 失败", e);
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "PDF 渲染失败: " + e.getMessage());
        }
    }

    /**
     * Excel 模板填充并转换为 PDF（通过 FastExcel 填充临时工作簿 -> POI 转结构化 XHTML -> OpenHTMLToPDF 输出）
     */
    public void renderExcelToPdfStream(SysPrintTemplate template,
                                       PrintDataProvider.PrintDataResult data,
                                       Map<String, Object> extraParams,
                                       OutputStream out) {
        Path tempXlsx = null;
        try {
            tempXlsx = Files.createTempFile("skboot-excel-pdf-", ".xlsx");
            try (OutputStream xlsxOut = Files.newOutputStream(tempXlsx)) {
                renderExcelToStream(template, data, extraParams, xlsxOut);
            }
            String tableHtml = convertXlsxToHtmlBody(tempXlsx);
            VelocityContext ctx = buildVelocityContext(template, data, extraParams);
            String fullXhtml = wrapXhtmlDocument(template, tableHtml, ctx);
            renderHtmlToPdfStream(fullXhtml, out);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Excel 转 PDF 失败: templateCode={}", template.getTemplateCode(), e);
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "Excel 转 PDF 失败: " + e.getMessage());
        } finally {
            if (tempXlsx != null) {
                try {
                    Files.deleteIfExists(tempXlsx);
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * 将填充后的 XLSX 转为 XHTML 表格体（保留合并单元格与多 Sheet 结构，单元格内容自动 HTML 转义）
     */
    public String convertXlsxToHtmlBody(Path xlsxPath) throws IOException {
        DataFormatter formatter = new DataFormatter(Locale.CHINA);
        StringBuilder sb = new StringBuilder();
        try (InputStream in = Files.newInputStream(xlsxPath);
             Workbook workbook = new XSSFWorkbook(in)) {
            int sheets = workbook.getNumberOfSheets();
            for (int s = 0; s < sheets; s++) {
                Sheet sheet = workbook.getSheetAt(s);
                if (sheet == null) {
                    continue;
                }
                if (sheets > 1) {
                    sb.append("<h3>").append(escapeHtml(sheet.getSheetName())).append("</h3>");
                }
                Map<String, int[]> mergeStartMap = new HashMap<>();
                Set<String> mergedSkipSet = new HashSet<>();
                for (int m = 0; m < sheet.getNumMergedRegions(); m++) {
                    CellRangeAddress region = sheet.getMergedRegion(m);
                    int rSpan = region.getLastRow() - region.getFirstRow() + 1;
                    int cSpan = region.getLastColumn() - region.getFirstColumn() + 1;
                    mergeStartMap.put(region.getFirstRow() + "," + region.getFirstColumn(), new int[]{rSpan, cSpan});
                    for (int r = region.getFirstRow(); r <= region.getLastRow(); r++) {
                        for (int c = region.getFirstColumn(); c <= region.getLastColumn(); c++) {
                            if (r != region.getFirstRow() || c != region.getFirstColumn()) {
                                mergedSkipSet.add(r + "," + c);
                            }
                        }
                    }
                }

                int lastRow = sheet.getLastRowNum();
                int maxCols = 0;
                for (int r = sheet.getFirstRowNum(); r <= lastRow; r++) {
                    Row row = sheet.getRow(r);
                    if (row != null && row.getLastCellNum() > maxCols) {
                        maxCols = row.getLastCellNum();
                    }
                }
                if (maxCols <= 0) {
                    continue;
                }
                sb.append("<table>");
                for (int r = sheet.getFirstRowNum(); r <= lastRow; r++) {
                    Row row = sheet.getRow(r);
                    sb.append("<tr>");
                    for (int c = 0; c < maxCols; c++) {
                        String key = r + "," + c;
                        if (mergedSkipSet.contains(key)) {
                            continue;
                        }
                        int[] spans = mergeStartMap.get(key);
                        sb.append("<td");
                        if (spans != null) {
                            if (spans[0] > 1) {
                                sb.append(" rowspan=\"").append(spans[0]).append("\"");
                            }
                            if (spans[1] > 1) {
                                sb.append(" colspan=\"").append(spans[1]).append("\"");
                            }
                        }
                        sb.append(">");
                        Cell cell = row != null ? row.getCell(c) : null;
                        String text = cell != null ? formatter.formatCellValue(cell) : "";
                        sb.append(escapeHtml(text));
                        sb.append("</td>");
                    }
                    sb.append("</tr>");
                }
                sb.append("</table>");
            }
        }
        return sb.toString();
    }

    private void renderExcelToStream(SysPrintTemplate template,
                                     PrintDataProvider.PrintDataResult data,
                                     Map<String, Object> extraParams,
                                     OutputStream out) {
        if (template.getExcelFileGroupId() == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "Excel 模板未绑定模板文件");
        }
        SysFileVersion ver = fileCenterService.resolveLatestVersion(template.getExcelFileGroupId());
        SysFileObject obj = fileCenterService.getObjectById(ver.getObjectId());
        StorageProvider provider = storageRouter.getProvider(obj.getStorageType());

        try (InputStream tplStream = provider.getObjectStream(obj.getBucket(), obj.getObjectKey(), null, null);
             ExcelWriter writer = FastExcel.write(out).withTemplate(tplStream).build()) {
            WriteSheet sheet = FastExcel.writerSheet().build();
            Map<String, Object> mainMap = new LinkedHashMap<>();
            if (data.getMain() != null) {
                mainMap.putAll(data.getMain());
            }
            if (extraParams != null) {
                mainMap.putAll(extraParams);
            }
            writer.fill(mainMap, sheet);
            if (data.getDetails() != null && !data.getDetails().isEmpty()) {
                writer.fill(data.getDetails(), sheet);
            }
        } catch (Exception e) {
            log.error("Excel 模板填充失败: templateCode={}", template.getTemplateCode(), e);
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "Excel 套打失败: " + e.getMessage());
        }
    }

    private PrintDataProvider.PrintDataResult loadBizData(SysPrintTemplate template, PrintExecuteDTO dto) {
        String bizType = StrUtil.blankToDefault(dto.getBizType(), template.getBizType());
        PrintDataProvider provider = dataProviderRegistry.findByBizType(bizType)
                .orElseThrow(() -> new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR,
                        "未找到业务打印数据源实现: " + bizType));

        // 强制校验当前用户对该业务单据的打印/读取权限（防打印 IDOR）
        checkPrintPermission(bizType, dto.getBizId(), provider);

        PrintDataProvider.PrintDataResult result = provider.loadPrintData(dto.getBizId());
        if (result == null) {
            return PrintDataProvider.PrintDataResult.builder()
                    .main(Collections.emptyMap())
                    .details(Collections.emptyList())
                    .build();
        }
        return result;
    }

    private void checkPrintPermission(String bizType, Long bizId, PrintDataProvider provider) {
        if (SecurityUtils.isRoot() || SecurityUtils.isSystemAdmin()) {
            return;
        }
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未登录用户无权执行打印操作");
        }
        if (provider.canPrint(bizId, userId)) {
            return;
        }
        boolean allowedByAttachmentSpi = attachmentHandlerRegistry != null
                && attachmentHandlerRegistry.findByBizType(bizType)
                        .map(h -> h.canRead(bizId, userId))
                        .orElse(false);
        if (!allowedByAttachmentSpi) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权限打印该业务单据");
        }
    }

    private VelocityContext buildVelocityContext(SysPrintTemplate template,
                                                 PrintDataProvider.PrintDataResult data,
                                                 Map<String, Object> extraParams) {
        VelocityContext ctx = new VelocityContext();
        Map<String, Object> main = data.getMain() != null ? data.getMain() : Collections.emptyMap();
        ctx.put("main", main);
        ctx.put("details", data.getDetails() != null ? data.getDetails() : Collections.emptyList());
        ctx.put("now", DateUtil.now());
        ctx.put("userName", StrUtil.blankToDefault(SecurityUtils.getUsername(), "system"));
        if (extraParams != null) {
            extraParams.forEach(ctx::put);
        }
        // 解析水印规则与防伪二维码内容，并生成 Base64 PNG Data URI
        ctx.put("watermark", evaluateInlineRule(template.getWatermarkRule(), ctx));
        String qrText = evaluateInlineRule(template.getQrCodeRule(), ctx);
        ctx.put("qrCodeText", qrText);
        ctx.put("qrCodeDataUri", StrUtil.isNotBlank(qrText) ? generateQrCodeDataUri(qrText, 160) : "");
        return ctx;
    }

    /**
     * 使用 ZXing 生成防伪验真二维码 PNG Base64 Data URI
     */
    public String generateQrCodeDataUri(String content, int size) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name());
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints);
            ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", pngOut);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(pngOut.toByteArray());
        } catch (Exception e) {
            log.warn("生成防伪二维码失败: content={}, err={}", content, e.getMessage());
            return "";
        }
    }

    private String evaluateInlineRule(String rule, VelocityContext ctx) {
        if (StrUtil.isBlank(rule)) {
            return "";
        }
        assertSafeVelocityExpression(rule);
        StringWriter w = new StringWriter();
        velocityEngine.evaluate(ctx, w, "rule", rule);
        return w.toString();
    }

    private void assertSafeVelocityExpression(String templateText) {
        if (StrUtil.isBlank(templateText)) {
            return;
        }
        if (DANGEROUS_VELOCITY_PATTERN.matcher(templateText).find()) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "模板包含被禁止的危险反射或命令执行表达式");
        }
    }

    private String buildPageCssRule(SysPrintTemplate template) {
        String orientation = "LANDSCAPE".equalsIgnoreCase(template.getOrientation()) ? "landscape" : "portrait";
        String sizeSpec;
        if ("CUSTOM".equalsIgnoreCase(template.getPaperSize())
                && template.getPaperWidthMm() != null && template.getPaperHeightMm() != null) {
            sizeSpec = template.getPaperWidthMm() + "mm " + template.getPaperHeightMm() + "mm";
        } else {
            String paper = StrUtil.blankToDefault(template.getPaperSize(), "A4");
            sizeSpec = paper + " " + orientation;
        }
        return "@page { size: " + sizeSpec + "; margin: 12mm; }";
    }

    /**
     * 注册中文字体：优先使用外部配置字体路径，其次内置开源 NotoSansSC.ttf（classpath），最后回退系统 TTF
     */
    private void registerCjkFont(PdfRendererBuilder builder) {
        if (StrUtil.isNotBlank(customFontPath)) {
            File custom = new File(customFontPath.trim());
            if (custom.exists() && custom.isFile()) {
                registerFileFontAliases(builder, custom);
                return;
            }
        }
        if (PrintEngineService.class.getResource(BUNDLED_CJK_FONT_RESOURCE) != null) {
            builder.useFont(() -> {
                InputStream is = PrintEngineService.class.getResourceAsStream(BUNDLED_CJK_FONT_RESOURCE);
                if (is == null) {
                    throw new UncheckedIOException(new FileNotFoundException(BUNDLED_CJK_FONT_RESOURCE));
                }
                return is;
            }, "NotoSansSC");
            return;
        }
        String[] fallbacks = {
                "C:/Windows/Fonts/simhei.ttf",
                "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttf",
                "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttf"
        };
        for (String path : fallbacks) {
            File f = new File(path);
            if (f.exists() && f.isFile()) {
                registerFileFontAliases(builder, f);
                return;
            }
        }
    }

    private void registerFileFontAliases(PdfRendererBuilder builder, File fontFile) {
        for (String family : List.of("NotoSansSC", "SimSun", "Microsoft YaHei")) {
            builder.useFont(() -> {
                try {
                    return new FileInputStream(fontFile);
                } catch (FileNotFoundException e) {
                    throw new UncheckedIOException(e);
                }
            }, family);
        }
    }

    /**
     * 安全加固版 VelocityEngine：启用 SecureUberspector + 危险类封禁 + 默认 HTML 转义
     */
    private static VelocityEngine createVelocityEngine() {
        VelocityEngine engine = new VelocityEngine();
        engine.setProperty("resource.loaders", "string");
        engine.setProperty("runtime.log.instance", org.slf4j.helpers.NOPLogger.NOP_LOGGER);
        engine.setProperty("introspector.uberspect.class",
                "org.apache.velocity.util.introspection.SecureUberspector");
        engine.setProperty("introspector.restrict.packages", "java.lang.reflect,java.nio.file,javax.script");
        engine.setProperty("introspector.restrict.classes",
                "java.lang.Class,java.lang.ClassLoader,java.lang.Compiler,java.lang.InheritableThreadLocal,"
                        + "java.lang.Package,java.lang.Process,java.lang.ProcessBuilder,java.lang.Runtime,"
                        + "java.lang.RuntimePermission,java.lang.SecurityManager,java.lang.System,"
                        + "java.lang.Thread,java.lang.ThreadGroup,java.lang.ThreadLocal");
        engine.setProperty("event_handler.reference_insertion.class",
                "org.apache.velocity.app.event.implement.EscapeHtmlReference");
        engine.init();
        return engine;
    }

    private String escapeHtml(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
