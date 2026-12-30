package com.sk.boot.support.file.security;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.config.property.FileStorageProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * 文件安全校验器
 *
 * <p>提供双层类型校验（高危黑名单 + 场景/全局扩展名白名单 + 文件头魔数校验）、
 * 文件名清洗、大小限制解析以及 {@code Content-Disposition} 安全编码。
 *
 * @author sk
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileSecurityValidator {

    private static final Set<String> DANGEROUS_EXTENSIONS = Set.of(
            "jsp", "jspx", "exe", "sh", "bat", "cmd", "ps1",
            "html", "htm", "svg", "js", "mjs", "php", "phtml",
            "asp", "aspx", "dll", "so", "jar", "war", "vbs", "msi"
    );

    private static final Set<String> PLAIN_TEXT_EXTENSIONS = Set.of("txt", "md", "csv", "json");

    private final FileStorageProperties fileStorageProperties;

    /**
     * 校验文件名与扩展名（高危黑名单 + 全局白名单）
     */
    public String validateAndExtractExt(String originalFilename) {
        return validateAndExtractExt(originalFilename, null);
    }

    /**
     * 校验文件名与扩展名（高危黑名单 + 业务场景白名单优先于全局白名单）
     */
    public String validateAndExtractExt(String originalFilename, Set<String> bizAllowedExtensions) {
        if (StrUtil.isBlank(originalFilename) || originalFilename.indexOf('\0') >= 0) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "非法文件名");
        }
        String sanitized = sanitizeFileName(originalFilename);
        String ext = FileUtil.getSuffix(sanitized);
        String lowerExt = StrUtil.isBlank(ext) ? "" : ext.trim().toLowerCase(Locale.ROOT);

        if (StrUtil.isBlank(lowerExt)) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "文件缺少扩展名");
        }
        if (DANGEROUS_EXTENSIONS.contains(lowerExt)) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "禁止上传高危/可执行文件类型: ." + lowerExt);
        }
        Set<String> allowed;
        if (bizAllowedExtensions != null && !bizAllowedExtensions.isEmpty()) {
            allowed = bizAllowedExtensions.stream()
                    .filter(StrUtil::isNotBlank)
                    .map(s -> s.trim().replaceFirst("^\\.", "").toLowerCase(Locale.ROOT))
                    .collect(java.util.stream.Collectors.toSet());
        } else {
            allowed = fileStorageProperties != null
                    ? fileStorageProperties.getAllowedExtensions()
                    : Set.of();
        }
        if (!allowed.isEmpty() && !allowed.contains(lowerExt)) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "不支持的文件类型: ." + lowerExt);
        }
        return lowerExt;
    }

    /**
     * 校验文件大小是否在全局上限内
     */
    public void validateFileSize(long fileSize) {
        if (fileSize <= 0) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "文件大小必须大于0");
        }
        long maxBytes = parseSizeBytes(fileStorageProperties != null && fileStorageProperties.getUpload() != null
                ? fileStorageProperties.getUpload().getMaxFileSize()
                : null);
        if (maxBytes > 0 && fileSize > maxBytes) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION,
                    "文件大小超出限制（最大允许 " + fileStorageProperties.getUpload().getMaxFileSize() + "）");
        }
    }

    /**
     * 文件头魔数校验：拦截空内容及伪装为图片/文档的脚本或可执行程序
     */
    public void validateMagicNumber(String ext, byte[] header, int length) {
        boolean enabled = fileStorageProperties == null
                || fileStorageProperties.getUpload() == null
                || fileStorageProperties.getUpload().isMagicCheckEnabled();
        if (!enabled || StrUtil.isBlank(ext)) {
            return;
        }
        if (header == null || length <= 0) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "文件内容为空，无法通过安全魔数校验");
        }
        String lowerExt = ext.toLowerCase(Locale.ROOT);

        // 1. 拦截明显的恶意可执行/脚本头
        if (length >= 2 && header[0] == 'M' && header[1] == 'Z') {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "检测到可执行文件头(MZ)，拒绝上传");
        }
        if (length >= 4 && header[0] == 0x7F && header[1] == 'E' && header[2] == 'L' && header[3] == 'F') {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "检测到ELF可执行文件头，拒绝上传");
        }

        // 剥离 UTF-8 BOM 后校验脚本文本头
        int textOffset = 0;
        if (length >= 3 && (header[0] & 0xFF) == 0xEF && (header[1] & 0xFF) == 0xBB && (header[2] & 0xFF) == 0xBF) {
            textOffset = 3;
        }
        int textLen = Math.max(0, Math.min(length, 64) - textOffset);
        String headText = new String(header, textOffset, textLen, StandardCharsets.UTF_8)
                .trim().toLowerCase(Locale.ROOT);
        if (!PLAIN_TEXT_EXTENSIONS.contains(lowerExt)) {
            if (headText.startsWith("<?php") || headText.startsWith("<script")
                    || headText.startsWith("<html") || headText.startsWith("<!doctype html")
                    || headText.startsWith("<svg") || headText.startsWith("#!/")
                    || headText.startsWith("<?xml") || headText.startsWith("<%")) {
                throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "检测到伪装脚本/高危文本头，拒绝上传");
            }
        }

        // 2. 常见二进制格式魔数强校验
        boolean matched = switch (lowerExt) {
            case "jpg", "jpeg" -> length >= 3 && (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8 && (header[2] & 0xFF) == 0xFF;
            case "png" -> length >= 4 && (header[0] & 0xFF) == 0x89 && header[1] == 'P' && header[2] == 'N' && header[3] == 'G';
            case "gif" -> length >= 4 && header[0] == 'G' && header[1] == 'I' && header[2] == 'F' && header[3] == '8';
            case "bmp" -> length >= 2 && header[0] == 'B' && header[1] == 'M';
            case "webp" -> length >= 12 && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                    && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P';
            case "pdf" -> length >= 4 && header[0] == '%' && header[1] == 'P' && header[2] == 'D' && header[3] == 'F';
            case "zip", "docx", "xlsx", "pptx", "odt", "ods", "odp" -> length >= 4
                    && header[0] == 0x50 && header[1] == 0x4B
                    && ((header[2] == 0x03 && header[3] == 0x04) || (header[2] == 0x05 && header[3] == 0x06));
            case "doc", "xls", "ppt" -> length >= 4 && (header[0] & 0xFF) == 0xD0 && (header[1] & 0xFF) == 0xCF
                    && (header[2] & 0xFF) == 0x11 && (header[3] & 0xFF) == 0xE0;
            default -> true;
        };
        if (!matched) {
            log.warn("文件魔数校验失败: ext={}", lowerExt);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION,
                    "文件内容与扩展名(." + lowerExt + ")不匹配，疑似伪造文件");
        }
    }

    /**
     * 清洗文件名，移除路径分隔符、控制字符及空字节
     */
    public String sanitizeFileName(String fileName) {
        if (StrUtil.isBlank(fileName)) {
            return "file";
        }
        String name = fileName.replace("\0", "")
                .replaceAll("[\\r\\n]", "");
        int lastSlash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (lastSlash >= 0) {
            name = name.substring(lastSlash + 1);
        }
        name = name.trim();
        return name.isEmpty() ? "file" : name;
    }

    /**
     * 构建符合 RFC 5987 的安全 Content-Disposition 响应头
     */
    public String buildContentDisposition(String fileName, boolean inline) {
        String safeName = sanitizeFileName(fileName);
        String encoded = URLEncoder.encode(safeName, StandardCharsets.UTF_8).replace("+", "%20");
        String type = inline ? "inline" : "attachment";
        return type + "; filename=\"" + encoded + "\"; filename*=UTF-8''" + encoded;
    }

    public long parseSizeBytes(String sizeText) {
        if (StrUtil.isBlank(sizeText)) {
            return -1;
        }
        String s = sizeText.trim().toUpperCase(Locale.ROOT);
        try {
            if (s.endsWith("GB")) {
                return Long.parseLong(s.substring(0, s.length() - 2).trim()) * 1024L * 1024L * 1024L;
            }
            if (s.endsWith("MB")) {
                return Long.parseLong(s.substring(0, s.length() - 2).trim()) * 1024L * 1024L;
            }
            if (s.endsWith("KB")) {
                return Long.parseLong(s.substring(0, s.length() - 2).trim()) * 1024L;
            }
            if (s.endsWith("B")) {
                return Long.parseLong(s.substring(0, s.length() - 1).trim());
            }
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
