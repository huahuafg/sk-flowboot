package com.sk.boot.support;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.sk.boot.biz.leave.flow.LeaveAttachmentHandler;
import com.sk.boot.biz.leave.flow.LeavePrintDataProvider;
import com.sk.boot.biz.leave.mapper.LeaveRequestMapper;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.config.property.DocOnlineProperties;
import com.sk.boot.config.property.FileStorageProperties;
import com.sk.boot.framework.security.model.SecurityUserDetails;
import com.sk.boot.framework.security.service.PermissionService;
import com.sk.boot.support.file.mapper.*;
import com.sk.boot.support.file.model.dto.BizAttachmentBindDTO;
import com.sk.boot.support.file.model.dto.FileUploadCompleteDTO;
import com.sk.boot.support.file.model.dto.FileUploadInitDTO;
import com.sk.boot.support.file.model.dto.FolderSaveDTO;
import com.sk.boot.support.file.model.entity.*;
import com.sk.boot.support.file.model.vo.FilePreviewVO;
import com.sk.boot.support.file.model.vo.FileUploadInitVO;
import com.sk.boot.support.file.model.vo.FileVersionVO;
import com.sk.boot.support.file.security.FilePermissionService;
import com.sk.boot.support.file.security.FileSecurityValidator;
import com.sk.boot.support.file.service.*;
import com.sk.boot.support.file.service.impl.LocalStorageProvider;
import com.sk.boot.support.file.spi.BizAttachmentHandler;
import com.sk.boot.support.file.spi.BizAttachmentHandlerRegistry;
import com.sk.boot.support.file.spi.StorageProvider;
import com.sk.boot.support.file.spi.StorageProviderRouter;
import com.sk.boot.support.mail.EmailService;
import com.sk.boot.support.message.controller.MessageCenterController;
import com.sk.boot.support.message.mapper.SysMessageDeliveryMapper;
import com.sk.boot.support.message.mapper.SysMessageMapper;
import com.sk.boot.support.message.mapper.SysMessageTemplateMapper;
import com.sk.boot.support.message.model.dto.MessageTemplateSaveDTO;
import com.sk.boot.support.message.model.entity.SysMessage;
import com.sk.boot.support.message.model.entity.SysMessageDelivery;
import com.sk.boot.support.message.model.entity.SysMessageTemplate;
import com.sk.boot.support.message.model.event.DomainMessageEvent;
import com.sk.boot.support.message.service.MessageCenterService;
import com.sk.boot.support.message.service.impl.EmailMessageChannelSender;
import com.sk.boot.support.message.service.impl.SseMessageChannelSender;
import com.sk.boot.support.message.spi.MessageChannelSender;
import com.sk.boot.support.message.spi.MessageChannelSenderRegistry;
import com.sk.boot.support.message.spi.MessageDispatchContext;
import com.sk.boot.support.print.controller.PrintController;
import com.sk.boot.support.print.model.dto.PrintTemplateSaveDTO;
import com.sk.boot.support.print.model.entity.SysPrintTemplate;
import com.sk.boot.support.print.service.PrintEngineService;
import com.sk.boot.support.print.spi.PrintDataProvider;
import com.sk.boot.support.print.spi.PrintDataProviderRegistry;
import com.sk.boot.support.sse.SseService;
import com.sk.boot.system.model.entity.Dept;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.DeptService;
import com.sk.boot.system.service.UserService;
import com.sk.boot.trail.service.AuditOperationService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 通用文件中心、DocOnline 签名与幂等集成、打印套打安全与中文 PDF、消息中心重试与权限全量回归单元测试
 */
class FilePrintMessageBaseTests {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    @BeforeAll
    static void initMybatisPlusLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> entityClass : List.of(
                SysFileObject.class,
                SysFileVersion.class,
                SysFileChunkSession.class,
                SysFileFolder.class,
                BizAttachment.class,
                SysPrintTemplate.class,
                SysMessageTemplate.class,
                SysMessage.class,
                SysMessageDelivery.class
        )) {
            if (TableInfoHelper.getTableInfo(entityClass) == null) {
                TableInfoHelper.initTableInfo(assistant, entityClass);
            }
        }
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void mockUser(Long userId, String username, Long deptId, Set<String> roles) {
        SecurityUserDetails details = new SecurityUserDetails();
        details.setUserId(userId);
        details.setUsername(username);
        details.setDeptId(deptId);
        details.setRoles(roles);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, List.of()));
    }

    @SuppressWarnings("unchecked")
    private <T> ObjectProvider<T> emptyProvider() {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        return provider;
    }

    @SuppressWarnings("unchecked")
    private <T> ObjectProvider<T> singleProvider(T instance) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(instance);
        return provider;
    }

    /* ==================== 1. 本地存储分片合并、Range 与路径穿越防护 ==================== */

    @Test
    void localStorageProviderShouldSupportChunksMergeRangeAndPathGuard(@TempDir Path tempDir) throws Exception {
        LocalStorageProvider provider = new LocalStorageProvider();
        provider.setPath(tempDir.toString());

        byte[] part0 = "Hello-".getBytes(StandardCharsets.UTF_8);
        byte[] part1 = "World-SKBoot!".getBytes(StandardCharsets.UTF_8);
        byte[] full = "Hello-World-SKBoot!".getBytes(StandardCharsets.UTF_8);
        String expectedSha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(full));

        String tempKey = "sess001";
        provider.putChunk("local", tempKey, 0, new ByteArrayInputStream(part0), part0.length);
        provider.putChunk("local", tempKey, 1, new ByteArrayInputStream(part1), part1.length);

        assertEquals(List.of(0, 1), provider.listUploadedChunks("local", tempKey, 2));

        String mergedSha = provider.mergeChunks("local", tempKey, 2, "20261123/test.txt", "text/plain");
        assertEquals(expectedSha, mergedSha);
        assertTrue(provider.objectExists("local", "20261123/test.txt"));
        assertEquals(full.length, provider.getObjectSize("local", "20261123/test.txt"));

        // Range 读取测试: bytes=6-10 -> "World"
        try (InputStream rangeIn = provider.getObjectStream("local", "20261123/test.txt", 6L, 10L)) {
            assertEquals("World", new String(rangeIn.readAllBytes(), StandardCharsets.UTF_8));
        }

        // 路径穿越拦截测试
        assertThrows(BusinessException.class, () -> provider.resolveSafePath("../../etc/passwd"));
        assertThrows(BusinessException.class, () -> provider.resolveSafePath("a\0b.txt"));

        provider.deleteChunks("local", tempKey);
        assertTrue(provider.listUploadedChunks("local", tempKey, 2).isEmpty());
        assertTrue(provider.deleteObject("local", "20261123/test.txt"));
        assertFalse(provider.objectExists("local", "20261123/test.txt"));
    }

    @Test
    void storageProviderRouterShouldRouteDefaultAndHistoricalTypes(@TempDir Path tempDir) {
        LocalStorageProvider local = new LocalStorageProvider();
        local.setPath(tempDir.toString());

        StorageProvider mockMinio = mock(StorageProvider.class);
        when(mockMinio.getStorageType()).thenReturn("minio");
        when(mockMinio.isAvailable()).thenReturn(true);

        FileStorageProperties props = new FileStorageProperties();
        props.setType("minio");

        StorageProviderRouter router = new StorageProviderRouter(List.of(local, mockMinio), props);
        assertEquals("minio", router.getDefaultProvider().getStorageType());
        assertEquals("local", router.getProvider("local").getStorageType());
    }

    /* ==================== 2. 文件魔数、BOM、空分片与虚报大小防绕过（P1-01） ==================== */

    @Test
    void securityValidatorShouldBlockSpoofedMagicBomEmptyAndDangerousExts() {
        FileStorageProperties props = new FileStorageProperties();
        props.getUpload().setAllowedExtensions(List.of("jpg", "png", "pdf", "docx", "txt"));
        props.getUpload().setMaxFileSize("10MB");

        FileSecurityValidator validator = new FileSecurityValidator(props);

        // 禁止危险后缀
        assertThrows(BusinessException.class, () -> validator.validateAndExtractExt("shell.jsp"));
        assertThrows(BusinessException.class, () -> validator.validateAndExtractExt("evil.exe"));

        // 业务场景白名单覆盖全局白名单
        assertThrows(BusinessException.class, () -> validator.validateAndExtractExt("avatar.pdf", Set.of("jpg", "png")));
        assertEquals("png", validator.validateAndExtractExt("avatar.PNG", Set.of("jpg", "png")));

        // 0 字节空头拦截（防止 0 字节首片绕过魔数校验）
        assertThrows(BusinessException.class, () -> validator.validateMagicNumber("png", new byte[0], 0));

        // 拦截 UTF-8 BOM + <?php 伪装
        byte[] bomPhp = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '<', '?', 'p', 'h', 'p'};
        assertThrows(BusinessException.class, () -> validator.validateMagicNumber("png", bomPhp, bomPhp.length));

        // 拦截 shebang 与 <?xml 伪装
        byte[] shebang = "#!/bin/sh\nrm -rf /".getBytes(StandardCharsets.UTF_8);
        assertThrows(BusinessException.class, () -> validator.validateMagicNumber("jpg", shebang, shebang.length));
        byte[] xmlPayload = "<?xml version=\"1.0\"?>".getBytes(StandardCharsets.UTF_8);
        assertThrows(BusinessException.class, () -> validator.validateMagicNumber("pdf", xmlPayload, xmlPayload.length));

        // 合法 PNG 魔数通过
        byte[] realPng = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        assertDoesNotThrow(() -> validator.validateMagicNumber("png", realPng, realPng.length));

        // Content-Disposition 安全编码
        String cd = validator.buildContentDisposition("../合同\r\n测试.pdf", false);
        assertTrue(cd.startsWith("attachment; filename="));
        assertFalse(cd.contains("\r"));
    }

    @Test
    void multiChunkUploadShouldRejectZeroByteChunkWrongSizeAndCompleteRealLargeFile(@TempDir Path tempDir) throws Exception {
        mockUser(10L, "alice", 100L, Set.of("EMPLOYEE"));

        LocalStorageProvider local = new LocalStorageProvider();
        local.setPath(tempDir.toString());
        FileStorageProperties props = new FileStorageProperties();
        props.setType("local");
        props.getUpload().setAllowedExtensions(List.of("pdf", "txt", "png"));
        props.getUpload().setMaxFileSize("20MB");
        props.getUpload().setChunkSize(4L * 1024 * 1024);

        SysFileObjectMapper objMapper = mock(SysFileObjectMapper.class);
        SysFileVersionMapper verMapper = mock(SysFileVersionMapper.class);
        SysFileChunkSessionMapper sessionMapper = mock(SysFileChunkSessionMapper.class);
        SysFileFolderMapper folderMapper = mock(SysFileFolderMapper.class);
        BizAttachmentMapper attachMapper = mock(BizAttachmentMapper.class);

        AtomicReference<SysFileChunkSession> savedSession = new AtomicReference<>();
        doAnswer(inv -> {
            SysFileChunkSession s = inv.getArgument(0);
            s.setId(1L);
            savedSession.set(s);
            return 1;
        }).when(sessionMapper).insert(any(SysFileChunkSession.class));
        when(sessionMapper.selectOne(any())).thenAnswer(inv -> savedSession.get());

        AtomicReference<SysFileObject> savedObj = new AtomicReference<>();
        doAnswer(inv -> {
            SysFileObject o = inv.getArgument(0);
            o.setId(501L);
            savedObj.set(o);
            return 1;
        }).when(objMapper).insert(any(SysFileObject.class));

        FilePermissionService permService = new FilePermissionService(
                attachMapper, verMapper, folderMapper, new BizAttachmentHandlerRegistry(List.of()), emptyProvider());

        FileCenterService center = new FileCenterService(
                objMapper, verMapper, sessionMapper, folderMapper, attachMapper,
                new StorageProviderRouter(List.of(local), props),
                new FileSecurityValidator(props),
                props,
                new BizAttachmentHandlerRegistry(List.of()),
                permService,
                emptyProvider(),
                emptyProvider());

        // 构造真实 > 10MB 的 PDF 二进制（合法 %PDF-1.7 头 + 3 个分片：4MB + 4MB + 3MB = 11MB）
        int totalLen = 11 * 1024 * 1024;
        byte[] fullBytes = new byte[totalLen];
        byte[] pdfHeader = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(pdfHeader, 0, fullBytes, 0, pdfHeader.length);
        Arrays.fill(fullBytes, pdfHeader.length, totalLen, (byte) 'A');
        String expectedSha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(fullBytes));

        FileUploadInitDTO initDTO = new FileUploadInitDTO();
        initDTO.setFileName("contract.pdf");
        initDTO.setFileSize((long) totalLen);
        initDTO.setSha256(expectedSha);
        initDTO.setMimeType("application/pdf");

        FileUploadInitVO initVO = center.initUpload(initDTO);
        assertFalse(initVO.isInstant());
        assertEquals(3, initVO.getTotalChunks());
        assertNotNull(initVO.getUploadId());

        // 1) 拦截 0 字节首片绕过
        MockMultipartFile emptyChunk = new MockMultipartFile("file", "chunk", "application/octet-stream", new byte[0]);
        assertThrows(BusinessException.class, () -> center.uploadChunk(initVO.getUploadId(), 0, emptyChunk));

        // 2) 拦截与声明长度不符的异常分片
        MockMultipartFile wrongSizeChunk = new MockMultipartFile("file", "chunk", "application/octet-stream", new byte[128]);
        assertThrows(BusinessException.class, () -> center.uploadChunk(initVO.getUploadId(), 0, wrongSizeChunk));

        // 3) 跨用户会话劫持拦截（用户 20 试图往用户 10 的会话传分片）
        mockUser(20L, "mallory", 100L, Set.of("EMPLOYEE"));
        MockMultipartFile chunk0 = new MockMultipartFile("file", "c0", "application/octet-stream",
                Arrays.copyOfRange(fullBytes, 0, 4 * 1024 * 1024));
        assertThrows(BusinessException.class, () -> center.uploadChunk(initVO.getUploadId(), 0, chunk0));

        // 4) 原用户上传全部分片并合并落库
        mockUser(10L, "alice", 100L, Set.of("EMPLOYEE"));
        center.uploadChunk(initVO.getUploadId(), 0, chunk0);
        center.uploadChunk(initVO.getUploadId(), 1, new MockMultipartFile("file", "c1", "application/octet-stream",
                Arrays.copyOfRange(fullBytes, 4 * 1024 * 1024, 8 * 1024 * 1024)));
        center.uploadChunk(initVO.getUploadId(), 2, new MockMultipartFile("file", "c2", "application/octet-stream",
                Arrays.copyOfRange(fullBytes, 8 * 1024 * 1024, totalLen)));

        FileUploadCompleteDTO completeDTO = new FileUploadCompleteDTO();
        completeDTO.setUploadId(initVO.getUploadId());
        FileVersionVO result = center.completeUpload(completeDTO);
        assertNotNull(result);
        assertEquals(expectedSha, result.getSha256());
        assertEquals((long) totalLen, result.getFileSize());
        assertNotNull(savedObj.get());
        assertEquals((long) totalLen, savedObj.get().getFileSize());
    }

    /* ==================== 3. 越权攻防回归测试（P0-05：跨组 versionId、借壳绑定、目录越权） ==================== */

    @Test
    void fileCenterAndAttachmentAndFolderShouldBlockIdorAndPrivilegeEscalation() {
        SysFileObjectMapper objMapper = mock(SysFileObjectMapper.class);
        SysFileVersionMapper verMapper = mock(SysFileVersionMapper.class);
        SysFileChunkSessionMapper sessionMapper = mock(SysFileChunkSessionMapper.class);
        SysFileFolderMapper folderMapper = mock(SysFileFolderMapper.class);
        BizAttachmentMapper attachMapper = mock(BizAttachmentMapper.class);
        PermissionService permPort = mock(PermissionService.class);
        when(permPort.hasPerm(anyString())).thenReturn(false);

        // 注册测试业务 SPI：用户 20 仅能读写自己的单据 200，不能读用户 10 的单据 100
        BizAttachmentHandler leaveHandler = new BizAttachmentHandler() {
            @Override public String getBizType() { return "leave"; }
            @Override public boolean canRead(Long bizId, Long userId) { return bizId.equals(userId * 10); }
        };
        BizAttachmentHandlerRegistry registry = new BizAttachmentHandlerRegistry(List.of(leaveHandler));

        FilePermissionService permService = new FilePermissionService(
                attachMapper, verMapper, folderMapper, registry, singleProvider(permPort));
        FileCenterService center = new FileCenterService(
                objMapper, verMapper, sessionMapper, folderMapper, attachMapper,
                new StorageProviderRouter(List.of(), new FileStorageProperties()),
                new FileSecurityValidator(new FileStorageProperties()),
                new FileStorageProperties(), registry, permService, emptyProvider(), emptyProvider());
        BizAttachmentService attachService = new BizAttachmentService(
                attachMapper, verMapper, objMapper, registry, permService);
        SysFileFolderService folderService = new SysFileFolderService(folderMapper, verMapper, permService);

        // 1) versionId 跨组 IDOR 拦截
        SysFileVersion victimVersion = new SysFileVersion();
        victimVersion.setId(999L);
        victimVersion.setFileGroupId(8888L);
        when(verMapper.selectById(999L)).thenReturn(victimVersion);
        assertThrows(BusinessException.class, () -> center.resolveVersion(7777L, 999L));

        // 2) 借壳绑定提权拦截：攻击者(user=20) 试图将他人私有文件(group=8888, createBy=10) 绑定到自己有权的业务单据(leave:200)
        mockUser(20L, "mallory", 2L, Set.of("EMPLOYEE"));
        SysFileVersion privateFile = new SysFileVersion();
        privateFile.setFileGroupId(8888L);
        privateFile.setCreateBy(10L);
        privateFile.setFolderId(null);
        privateFile.setIsLatest(1);
        when(attachMapper.selectList(any())).thenReturn(List.of());
        when(verMapper.selectOne(any())).thenReturn(privateFile);

        BizAttachmentBindDTO hijackBind = new BizAttachmentBindDTO();
        hijackBind.setBizType("leave");
        hijackBind.setBizId(200L); // mallory 对自己的单据 200 有写权限
        hijackBind.setFileGroupIds(List.of(8888L)); // 但对他人文件 8888 无读权限
        assertThrows(BusinessException.class, () -> attachService.bind(hijackBind));

        // 3) 未注册 SPI 时默认拒绝（Fail-Closed）
        BizAttachmentBindDTO unregisteredBind = new BizAttachmentBindDTO();
        unregisteredBind.setBizType("secret_module");
        unregisteredBind.setBizId(1L);
        unregisteredBind.setFileGroupIds(List.of(8888L));
        assertThrows(BusinessException.class, () -> attachService.bind(unregisteredBind));

        // 4) 普通用户越权创建 SYS 公共目录或删改他人私人目录被拒
        FolderSaveDTO sysFolderDto = new FolderSaveDTO();
        sysFolderDto.setOwnerType("SYS");
        sysFolderDto.setFolderName("恶意公共目录");
        assertThrows(BusinessException.class, () -> folderService.createFolder(sysFolderDto));

        SysFileFolder aliceFolder = new SysFileFolder();
        aliceFolder.setId(55L);
        aliceFolder.setOwnerType("USER");
        aliceFolder.setOwnerId(10L);
        aliceFolder.setCreateBy(10L);
        when(folderMapper.selectById(55L)).thenReturn(aliceFolder);
        assertThrows(BusinessException.class, () -> folderService.renameFolder(55L, "hacked"));
        assertThrows(BusinessException.class, () -> folderService.deleteFolder(55L));

        // 5) 非法 Range 头返回 416 而非 500
        mockUser(10L, "alice", 1L, Set.of("ROOT"));
        SysFileObject rangeObj = new SysFileObject();
        rangeObj.setId(1L);
        rangeObj.setFileSize(1024L);
        rangeObj.setStorageType("local");
        privateFile.setObjectId(1L);
        privateFile.setOriginalName("a.txt");
        when(objMapper.selectById(1L)).thenReturn(rangeObj);
        StorageProvider dummyProvider = mock(StorageProvider.class);
        when(dummyProvider.getStorageType()).thenReturn("local");
        when(dummyProvider.isAvailable()).thenReturn(true);
        FileCenterService centerWithLocal = new FileCenterService(
                objMapper, verMapper, sessionMapper, folderMapper, attachMapper,
                new StorageProviderRouter(List.of(dummyProvider), new FileStorageProperties()),
                new FileSecurityValidator(new FileStorageProperties()),
                new FileStorageProperties(), registry, permService, emptyProvider(), emptyProvider());
        MockHttpServletResponse resp = new MockHttpServletResponse();
        assertDoesNotThrow(() -> centerWithLocal.downloadFile(8888L, null, false, "bytes=abc-def", resp));
        assertEquals(416, resp.getStatus());
    }

    /* ==================== 4. saveFromStream 真实大小统计与内容无变化复用（P1-02） ==================== */

    @Test
    void saveFromStreamShouldRecordRealSizeAndSkipDuplicateVersionWhenUnchanged(@TempDir Path tempDir) {
        mockUser(1L, "admin", 1L, Set.of("ROOT"));
        LocalStorageProvider local = new LocalStorageProvider();
        local.setPath(tempDir.toString());
        FileStorageProperties props = new FileStorageProperties();
        props.setType("local");
        props.getUpload().setAllowedExtensions(List.of("pdf"));

        SysFileObjectMapper objMapper = mock(SysFileObjectMapper.class);
        SysFileVersionMapper verMapper = mock(SysFileVersionMapper.class);
        AtomicReference<SysFileObject> storedObj = new AtomicReference<>();
        AtomicReference<SysFileVersion> storedVer = new AtomicReference<>();

        doAnswer(inv -> {
            SysFileObject o = inv.getArgument(0);
            o.setId(301L);
            storedObj.set(o);
            return 1;
        }).when(objMapper).insert(any(SysFileObject.class));
        when(objMapper.selectById(301L)).thenAnswer(inv -> storedObj.get());
        doAnswer(inv -> {
            SysFileVersion v = inv.getArgument(0);
            v.setId(401L);
            storedVer.set(v);
            return 1;
        }).when(verMapper).insert(any(SysFileVersion.class));
        when(verMapper.selectOne(any())).thenAnswer(inv -> storedVer.get());

        FileCenterService center = new FileCenterService(
                objMapper, verMapper, mock(SysFileChunkSessionMapper.class),
                mock(SysFileFolderMapper.class), mock(BizAttachmentMapper.class),
                new StorageProviderRouter(List.of(local), props),
                new FileSecurityValidator(props), props,
                new BizAttachmentHandlerRegistry(List.of()),
                mock(FilePermissionService.class), emptyProvider(), emptyProvider());

        byte[] pdfBytes = "%PDF-1.4\nhello doconline content".getBytes(StandardCharsets.UTF_8);
        FileVersionVO v1 = center.saveFromStream(
                null, new ByteArrayInputStream(pdfBytes), -1L,
                "report.pdf", "application/pdf", "DOCONLINE_EDIT", "初始同步", null);
        assertEquals((long) pdfBytes.length, v1.getFileSize());
        assertEquals((long) pdfBytes.length, storedObj.get().getFileSize());

        // 内容完全相同时不生成冗余版本
        FileCenterService.SaveStreamResult sameRes = center.saveFromStreamIfChanged(
                v1.getFileGroupId(), new ByteArrayInputStream(pdfBytes), -1L,
                "report.pdf", "application/pdf", "DOCONLINE_EDIT", "二次同步", null, 1L);
        assertFalse(sameRes.changed());
        assertEquals(1, sameRes.version().getVersionNo());
    }

    /* ==================== 5. DocOnline 签名、幂等预览/编辑与主动同步审计闭环（P0-07 + P2-02） ==================== */

    @Test
    void docOnlineClientShouldComputeAndVerifySignature() {
        DocOnlineProperties props = new DocOnlineProperties();
        props.setEnabled(true);
        props.setBaseUrl("http://localhost:8080");
        props.setApiKey("dg_test_key");
        props.setApiSecret("sec_test_secret");

        DocOnlineClient client = new DocOnlineClient(props, JSON_MAPPER);
        long ts = System.currentTimeMillis();
        String docId = "skboot_1001";
        String sig = client.computeSignature(ts, docId);

        assertEquals(32, sig.length());
        assertTrue(client.verifyCallbackSignature("dg_test_key", String.valueOf(ts), docId, sig));
        assertFalse(client.verifyCallbackSignature("dg_test_key", String.valueOf(ts), docId, "wrong_sig"));
    }

    @Test
    void docOnlineServiceShouldReuseExistingDocumentAndAuditOnActiveSync() {
        mockUser(10L, "alice", 100L, Set.of("EMPLOYEE"));

        FileCenterService fileCenter = mock(FileCenterService.class);
        StorageProviderRouter router = mock(StorageProviderRouter.class);
        DocOnlineClient client = mock(DocOnlineClient.class);
        AuditOperationService auditService = mock(AuditOperationService.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        when(client.isEnabled()).thenReturn(true);

        SysFileVersion ver = new SysFileVersion();
        ver.setId(1L);
        ver.setFileGroupId(100L);
        ver.setVersionNo(1);
        ver.setObjectId(11L);
        ver.setOriginalName("合同.docx");
        ver.setExt("docx");
        ver.setCreateBy(10L);

        SysFileObject obj = new SysFileObject();
        obj.setId(11L);
        obj.setStorageType("local");
        obj.setBucket("local");
        obj.setObjectKey("2026/a.docx");
        obj.setMimeType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        obj.setFileSize(2048L);

        when(fileCenter.resolveLatestVersion(100L)).thenReturn(ver);
        when(fileCenter.getObjectById(11L)).thenReturn(obj);

        // 二次预览时文档已存在 -> 不再调用 createDocument，直接调 getPreviewUrl
        when(client.documentExists("skboot_100_v1")).thenReturn(true);
        when(client.getPreviewUrl(eq("skboot_100_v1"), eq("10"), anyString()))
                .thenReturn("http://doconline/page/editor.html?docId=skboot_100_v1&mode=preview");

        DocOnlineService docOnlineService = new DocOnlineService(
                fileCenter, router, client, new DocOnlineProperties(), new FileStorageProperties(),
                emptyProvider(), singleProvider(auditService), publisher);

        FilePreviewVO previewVO = docOnlineService.preview(100L);
        assertEquals("DOCONLINE", previewVO.getMode());
        assertEquals("skboot_100_v1", previewVO.getDocumentId());
        assertNotNull(previewVO.getWatermarkText());
        verify(client, never()).createDocument(any(), any(), any(), any(), any(), any(), any(), anyLong());

        // 二次编辑时文档已存在 -> 复用协同编辑会话 skboot_100_e1
        when(client.documentExists("skboot_100_e1")).thenReturn(true);
        when(client.getEditUrl("skboot_100_e1", "10", "alice"))
                .thenReturn("http://doconline/page/editor.html?docId=skboot_100_e1");
        FilePreviewVO editVO = docOnlineService.edit(100L);
        assertTrue(editVO.isEditable());
        assertEquals("skboot_100_e1", editVO.getDocumentId());

        // 主动同步：拉取最新流生成 v2 -> 记录 AuditOperation 哈希链 + 发布 DomainMessageEvent
        doAnswer(inv -> {
            Consumer<InputStream> consumer = inv.getArgument(1);
            consumer.accept(new ByteArrayInputStream(new byte[]{0x50, 0x4B, 0x03, 0x04, 1, 2, 3}));
            return null;
        }).when(client).downloadDocumentStream(eq("skboot_100_e1"), any());

        FileVersionVO v2 = FileVersionVO.builder()
                .versionId(2L).fileGroupId(100L).versionNo(2)
                .originalName("合同.docx").fileSize(7L).sha256("abc").build();
        when(fileCenter.saveFromStreamIfChanged(eq(100L), any(), eq(-1L), eq("合同.docx"), anyString(),
                eq("DOCONLINE_EDIT"), anyString(), any(), eq(10L)))
                .thenReturn(new FileCenterService.SaveStreamResult(v2, true));

        FileVersionVO synced = docOnlineService.syncFromDocOnline(100L, "skboot_100_e1");
        assertEquals(2, synced.getVersionNo());
        verify(auditService).record(eq("file"), eq("100"), eq("doconline_sync"), any());
        verify(publisher).publishEvent(any(DomainMessageEvent.class));
    }

    /* ==================== 6. 打印引擎 SSTI 拦截、XSS 转义、SSRF 拦截、中文 PDF 提取、二维码与 Excel→PDF ==================== */

    @Test
    void printEngineShouldBlockSstiEscapeXssRenderChinesePdfQrCodeAndExcelToPdf(@TempDir Path tempDir) throws Exception {
        PrintEngineService engine = new PrintEngineService(
                null, new PrintDataProviderRegistry(List.of()),
                null, null, null, new FileSecurityValidator(new FileStorageProperties()));

        // 1) Velocity SSTI RCE 载荷拦截
        SysPrintTemplate maliciousTpl = new SysPrintTemplate();
        maliciousTpl.setTemplateCode("EVIL");
        maliciousTpl.setTemplateContent("#set($rt=\"\".class.forName(\"java.lang.Runtime\").getRuntime())$rt.exec(\"calc\")");
        assertThrows(BusinessException.class, () -> engine.renderHtml(
                maliciousTpl, PrintDataProvider.PrintDataResult.builder().main(Map.of()).build(), Map.of()));

        // 2) 中文渲染 + XSS/特殊字符转义 + 水印 + ZXing 防伪二维码 + SSRF 外部图片拦截
        SysPrintTemplate tpl = new SysPrintTemplate();
        tpl.setTemplateCode("CN_PO_A4");
        tpl.setPaperSize("A4");
        tpl.setOrientation("PORTRAIT");
        tpl.setWatermarkRule("内部机密-${userName}");
        tpl.setQrCodeRule("https://verify.skboot.local/po/${main.code}");
        tpl.setTemplateContent(
                "<h1>${main.title}</h1>"
                        + "<p>${main.note}</p>"
                        + "<img src=\"file:///C:/Windows/win.ini\"/>"
                        + "<table>#foreach($d in $details)<tr><td>${d.item}</td></tr>#end</table>");

        PrintDataProvider.PrintDataResult data = PrintDataProvider.PrintDataResult.builder()
                .title("采购审批单")
                .main(Map.of(
                        "code", "PO-2026-001",
                        "title", "采购审批套打单-测试中文",
                        "note", "<script>alert(1)</script> & 合同金额 < 100万"))
                .details(List.of(Map.of("item", "机柜服务器设备")))
                .build();

        String xhtml = engine.renderHtml(tpl, data, Map.of("userName", "管理员"));
        assertTrue(xhtml.contains("采购审批套打单-测试中文"), "xhtml=" + xhtml);
        assertTrue(xhtml.contains("机柜服务器设备"), "xhtml=" + xhtml);
        assertTrue(xhtml.contains("&lt;script&gt;alert(1)&lt;/script&gt;"), "xhtml=" + xhtml);
        assertTrue(xhtml.contains("内部机密-管理员"));
        assertTrue(xhtml.contains("data:image/png;base64,"), "应自动渲染 ZXing 防伪验真二维码 PNG Data URI");
        assertTrue(xhtml.contains("@page { size: A4 portrait;"));

        ByteArrayOutputStream pdfOut = new ByteArrayOutputStream();
        engine.renderHtmlToPdfStream(xhtml, pdfOut);
        byte[] pdfBytes = pdfOut.toByteArray();
        assertTrue(pdfBytes.length > 1000);
        assertEquals("%PDF", new String(pdfBytes, 0, 4, StandardCharsets.US_ASCII));

        // 使用 PDFBox 提取文本（NFKC 归一化处理 Noto CJK 兼容表意文字同形 GID 映射），验证中文未乱码
        try (PDDocument doc = PDDocument.load(pdfBytes)) {
            String extracted = java.text.Normalizer.normalize(
                    new PDFTextStripper().getText(doc), java.text.Normalizer.Form.NFKC);
            assertTrue(extracted.contains("采购审批套打单"), "PDF 中应完整保留中文标题，实际提取: [" + extracted + "]");
            assertTrue(extracted.contains("机柜服务器设备"), "PDF 中应完整保留中文明细，实际提取: [" + extracted + "]");
        }

        // 3) Excel 转 HTML → PDF 通道测试
        Path sampleXlsx = tempDir.resolve("sample.xlsx");
        try (Workbook wb = new XSSFWorkbook(); OutputStream os = Files.newOutputStream(sampleXlsx)) {
            Sheet sheet = wb.createSheet("报价单");
            Row r0 = sheet.createRow(0);
            r0.createCell(0).setCellValue("物料名称");
            r0.createCell(1).setCellValue("金额");
            Row r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("企业级存储阵列");
            r1.createCell(1).setCellValue("128000");
            wb.write(os);
        }
        String excelBody = engine.convertXlsxToHtmlBody(sampleXlsx);
        assertTrue(excelBody.contains("企业级存储阵列"));
        SysPrintTemplate excelPdfTpl = new SysPrintTemplate();
        excelPdfTpl.setTemplateCode("XLS_TEST");
        excelPdfTpl.setPaperSize("A4");
        excelPdfTpl.setOrientation("LANDSCAPE");
        excelPdfTpl.setTemplateContent(excelBody);
        ByteArrayOutputStream excelPdfOut = new ByteArrayOutputStream();
        engine.renderHtmlToPdfStream(engine.renderHtml(excelPdfTpl,
                PrintDataProvider.PrintDataResult.builder().main(Map.of()).build(), Map.of()), excelPdfOut);
        try (PDDocument doc = PDDocument.load(excelPdfOut.toByteArray())) {
            String extracted = java.text.Normalizer.normalize(
                    new PDFTextStripper().getText(doc), java.text.Normalizer.Form.NFKC);
            assertTrue(extracted.contains("企业级存储阵列"));
        }
    }

    /* ==================== 7. 消息中心重试反序列化、邮件失败恢复、SSE 防覆写与控制器权限 ==================== */

    @Test
    void messageCenterRetryEmailRecoveryAndSseExtraIsolationShouldWork() {
        SysMessageTemplateMapper tplMapper = mock(SysMessageTemplateMapper.class);
        SysMessageMapper msgMapper = mock(SysMessageMapper.class);
        SysMessageDeliveryMapper delMapper = mock(SysMessageDeliveryMapper.class);

        AtomicBoolean smtpUp = new AtomicBoolean(false);
        EmailService emailService = new EmailService() {
            @Override public void send(String to, String subject, String text) {}
            @Override public void sendWithAttachment(String to, String subject, String text, String filePath) {}
            @Override
            public void sendStrict(String to, String subject, String text) {
                if (!smtpUp.get()) {
                    throw new RuntimeException("SMTP timeout");
                }
            }
        };
        EmailMessageChannelSender emailSender = new EmailMessageChannelSender(singleProvider(emailService));
        SseService sseService = mock(SseService.class);
        SseMessageChannelSender sseSender = new SseMessageChannelSender(sseService);

        MessageChannelSenderRegistry msgReg = new MessageChannelSenderRegistry(List.of(emailSender, sseSender));
        MessageCenterService msgService = new MessageCenterService(tplMapper, msgMapper, delMapper, msgReg, null, JSON_MAPPER);

        // 1) 模板占位符替换
        String rendered = msgService.renderTemplate("文档「${fileName}」已更新为 v${versionNo}",
                Map.of("fileName", "合同.docx", "versionNo", 2), "");
        assertEquals("文档「合同.docx」已更新为 v2", rendered);

        // 2) 邮件发送失败 -> 记录 FAILED 且完整序列化 payloadJson -> SMTP 恢复后重试反序列化恢复并 SUCCESS
        AtomicReference<SysMessageDelivery> savedDelivery = new AtomicReference<>();
        doAnswer(inv -> {
            SysMessageDelivery d = inv.getArgument(0);
            d.setId(701L);
            savedDelivery.set(d);
            return 1;
        }).when(delMapper).insert(any(SysMessageDelivery.class));
        when(delMapper.selectById(701L)).thenAnswer(inv -> savedDelivery.get());

        MessageDispatchContext ctx = MessageDispatchContext.builder()
                .eventId("evt-1").eventCode("TODO_ARRIVED").bizType("workflow").bizId("9001")
                .receiverId(10L).receiverUsername("alice").receiverEmail("alice@example.com")
                .title("审批待办").content("请审批").sseTopic("flow-todo")
                .extra(Map.of("eventCode", "HIJACKED_KEY", "nodeName", "财务审核"))
                .build();

        msgService.deliverSingleChannel("EMAIL", ctx);
        assertEquals("FAILED", savedDelivery.get().getStatus());
        assertEquals(1, savedDelivery.get().getRetryCount());
        assertNotNull(savedDelivery.get().getNextRetryTime());

        // 验证 Jackson 3 反序列化完整保留全部字段
        MessageDispatchContext restored = msgService.deserializeContext(savedDelivery.get());
        assertEquals("alice@example.com", restored.getReceiverEmail());
        assertEquals("alice", restored.getReceiverUsername());
        assertEquals("flow-todo", restored.getSseTopic());
        assertEquals("workflow", restored.getBizType());

        // SMTP 恢复后执行补偿重试 -> SUCCESS
        smtpUp.set(true);
        assertTrue(msgService.retryDelivery(701L));
        assertEquals("SUCCESS", savedDelivery.get().getStatus());

        // 3) 接收人无邮箱 -> 标记 SKIPPED（不可误标 SUCCESS）
        MessageDispatchContext noEmailCtx = MessageDispatchContext.builder()
                .eventId("evt-2").eventCode("TODO_ARRIVED").receiverId(11L).title("t").content("c").build();
        msgService.deliverSingleChannel("EMAIL", noEmailCtx);
        assertEquals("SKIPPED", savedDelivery.get().getStatus());
        assertNull(savedDelivery.get().getNextRetryTime());

        // 4) 未知渠道 -> 直接置 DEAD 且 nextRetryTime 为空
        msgService.deliverSingleChannel("UNKNOWN_CH", ctx);
        assertEquals("DEAD", savedDelivery.get().getStatus());
        assertNull(savedDelivery.get().getNextRetryTime());

        // 5) SSE extra 不覆写顶层系统字段 eventCode
        sseSender.send(ctx);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(sseService).sendToUser(eq("alice"), eq("flow-todo"), payloadCaptor.capture());
        assertEquals("TODO_ARRIVED", payloadCaptor.getValue().get("eventCode"));
        assertTrue(payloadCaptor.getValue().get("extra") instanceof Map);
    }

    @Test
    void storageMigrationShouldRejectSameSourceAndDeleteOldBucketOnly() {
        SysFileObjectMapper objMapper = mock(SysFileObjectMapper.class);
        StorageProvider local = mock(StorageProvider.class);
        StorageProvider minio = mock(StorageProvider.class);
        when(local.getStorageType()).thenReturn("local");
        when(local.isAvailable()).thenReturn(true);
        when(minio.getStorageType()).thenReturn("minio");
        when(minio.isAvailable()).thenReturn(true);

        StorageProviderRouter router = new StorageProviderRouter(List.of(local, minio), new FileStorageProperties());
        FileStorageMigrationService migration = new FileStorageMigrationService(objMapper, router);

        // 禁止同源迁移
        assertThrows(BusinessException.class, () -> migration.migrateBatch("local", "local", 10));

        SysFileObject obj = new SysFileObject();
        obj.setId(88L);
        obj.setStorageType("local");
        obj.setBucket("old_local_bucket");
        obj.setObjectKey("2026/a.pdf");
        obj.setFileSize(5L);
        obj.setMimeType("application/pdf");
        when(objMapper.selectList(any())).thenReturn(List.of(obj));
        when(local.getObjectStream("old_local_bucket", "2026/a.pdf", null, null))
                .thenReturn(new ByteArrayInputStream(new byte[]{1, 2, 3, 4, 5}));
        when(minio.putObject(eq("2026/a.pdf"), any(), eq(5L), eq("application/pdf")))
                .thenReturn("new_minio_bucket");
        when(objMapper.update(isNull(), any())).thenReturn(1);

        int count = migration.migrateBatch("local", "minio",
                LocalDateTime.now().minusDays(7), LocalDateTime.now(), 10);
        assertEquals(1, count);
        // 必须删除旧桶名而非新桶名，且禁止 updateById 覆写 ref_count
        verify(local).deleteObject("old_local_bucket", "2026/a.pdf");
        verify(local, never()).deleteObject("new_minio_bucket", "2026/a.pdf");
        verify(objMapper, never()).updateById(any(SysFileObject.class));
    }

    @Test
    void adminControllersShouldEnforcePreAuthorizeAndUseValidatedDtos() throws Exception {
        Method printList = PrintController.class.getMethod("listTemplates", String.class, String.class, long.class, long.class);
        Method printSave = PrintController.class.getMethod("saveTemplate", PrintTemplateSaveDTO.class);
        Method printDel = PrintController.class.getMethod("deleteTemplate", Long.class);
        assertNotNull(printList.getAnnotation(PreAuthorize.class));
        assertNotNull(printSave.getAnnotation(PreAuthorize.class));
        assertNotNull(printDel.getAnnotation(PreAuthorize.class));

        Method msgTplList = MessageCenterController.class.getMethod("listTemplates");
        Method msgTplSave = MessageCenterController.class.getMethod("saveTemplate", MessageTemplateSaveDTO.class);
        Method msgTplDel = MessageCenterController.class.getMethod("deleteTemplate", Long.class);
        Method msgDelList = MessageCenterController.class.getMethod("listDeliveries", String.class, long.class, long.class);
        Method msgRetry = MessageCenterController.class.getMethod("retry", Long.class);
        for (Method m : List.of(msgTplList, msgTplSave, msgTplDel, msgDelList, msgRetry)) {
            assertNotNull(m.getAnnotation(PreAuthorize.class), "缺少 @PreAuthorize: " + m.getName());
        }
    }

    @Test
    void leaveSpiHandlersShouldEnforcePermissionsAndLoadPrintData() {
        LeaveRequestMapper leaveMapper = mock(LeaveRequestMapper.class);
        UserService userService = mock(UserService.class);
        DeptService deptService = mock(DeptService.class);

        LeaveRequest leave = new LeaveRequest();
        leave.setId(5001L);
        leave.setApplicant("zhangsan");
        leave.setApplicantName("张三");
        leave.setCreateBy("10");
        leave.setDeptId(100L);
        leave.setDeptName("研发部");
        leave.setLeaveType("annual");
        leave.setStartDate(LocalDate.of(2026, 5, 1));
        leave.setEndDate(LocalDate.of(2026, 5, 3));
        leave.setDays(new BigDecimal("3.0"));
        leave.setReason("家庭旅行");
        leave.setStatus(1);
        leave.setCreateTime(LocalDateTime.of(2026, 4, 28, 9, 30, 0));
        when(leaveMapper.selectById(5001L)).thenReturn(leave);

        SysUser zhangsan = new SysUser();
        zhangsan.setId(10L);
        zhangsan.setUsername("zhangsan");
        when(userService.getById(10L)).thenReturn(zhangsan);

        LeaveAttachmentHandler attachmentHandler = new LeaveAttachmentHandler(leaveMapper, userService);
        // 申请人本人可读写，非相关用户无权读取
        mockUser(10L, "zhangsan", 100L, Set.of("USER"));
        assertTrue(attachmentHandler.canRead(5001L, 10L));
        assertTrue(attachmentHandler.canWrite(5001L, 10L));

        mockUser(99L, "stranger", 200L, Set.of("USER"));
        when(userService.getById(99L)).thenReturn(new SysUser());
        assertFalse(attachmentHandler.canRead(5001L, 99L));
        assertFalse(attachmentHandler.canWrite(5001L, 99L));

        // 已通过终态仅可读不可写（非管理员）
        leave.setStatus(2);
        mockUser(10L, "zhangsan", 100L, Set.of("USER"));
        assertTrue(attachmentHandler.canRead(5001L, 10L));
        assertFalse(attachmentHandler.canWrite(5001L, 10L));

        // 管理员可写终态
        mockUser(1L, "admin", 100L, Set.of("ADMIN"));
        assertTrue(attachmentHandler.canWrite(5001L, 1L));

        // 打印数据组装
        LeavePrintDataProvider printProvider = new LeavePrintDataProvider(
                leaveMapper, attachmentHandler, userService, deptService);
        assertEquals("leave", printProvider.getBizType());
        mockUser(10L, "zhangsan", 100L, Set.of("USER"));
        assertTrue(printProvider.canPrint(5001L, 10L));
        mockUser(99L, "stranger", 200L, Set.of("USER"));
        assertFalse(printProvider.canPrint(5001L, 99L));

        PrintDataProvider.PrintDataResult data = printProvider.loadPrintData(5001L);
        assertEquals("请假审批单_5001", data.getTitle());
        assertEquals("张三", data.getMain().get("applicantName"));
        assertEquals("年假", data.getMain().get("leaveTypeLabel"));
        assertEquals("已通过", data.getMain().get("statusLabel"));
        assertEquals("3", data.getMain().get("days"));
        assertEquals("2026-04-28 09:30:00", data.getMain().get("createTime"));
    }
}
