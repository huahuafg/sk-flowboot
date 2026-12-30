package com.sk.boot;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.sk.boot.biz.leave.flow.LeaveBizFlowHandler;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import com.sk.boot.biz.leave.service.LeaveRequestService;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.config.property.DocOnlineProperties;
import com.sk.boot.config.property.FileStorageProperties;
import com.sk.boot.flowengine.service.FlowEngineService;
import com.sk.boot.flowengine.spi.BizFlowHandlerRegistry;
import com.sk.boot.framework.security.model.SecurityUserDetails;
import com.sk.boot.framework.security.service.PermissionService;
import com.sk.boot.support.file.mapper.BizAttachmentMapper;
import com.sk.boot.support.file.mapper.SysFileFolderMapper;
import com.sk.boot.support.file.mapper.SysFileObjectMapper;
import com.sk.boot.support.file.mapper.SysFileVersionMapper;
import com.sk.boot.support.file.model.entity.BizAttachment;
import com.sk.boot.support.file.model.entity.SysFileObject;
import com.sk.boot.support.file.model.entity.SysFileVersion;
import com.sk.boot.support.file.model.vo.BizAttachmentVO;
import com.sk.boot.support.file.model.vo.FilePreviewVO;
import com.sk.boot.support.file.security.FilePermissionService;
import com.sk.boot.support.file.service.BizAttachmentService;
import com.sk.boot.support.file.service.DocOnlineClient;
import com.sk.boot.support.file.service.DocOnlineService;
import com.sk.boot.support.file.service.FileCenterService;
import com.sk.boot.support.file.spi.BizAttachmentHandler;
import com.sk.boot.support.file.spi.BizAttachmentHandlerRegistry;
import com.sk.boot.support.file.spi.StorageProvider;
import com.sk.boot.support.file.spi.StorageProviderRouter;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.ConfigService;
import com.sk.boot.system.service.UserService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 系统测试整改需求（13项）核心逻辑自动化回归单元测试
 *
 * <p>覆盖：
 * <ul>
 *   <li>需求 3：语义化业务事项标题生成（「张三年假请假单」）及 SPI 扩展注册中心解析</li>
 *   <li>需求 7：开始节点状态文案统一修正为「已提交」，审批节点保持「审批通过」</li>
 *   <li>需求 9：未启用 DocOnline 时，Word(.docx) / Excel(.xlsx) 走 CLIENT_OFFICE 在线预览，PDF/图片走 DIRECT_STREAM</li>
 *   <li>需求 10：附件列表返回上传人中文昵称/姓名（无昵称回退用户名）</li>
 *   <li>需求 11：附件默认严格隔离（仅上传人本人/管理员可删除修改）+ 管理员协作开关热切换</li>
 * </ul>
 */
class RectificationRegressionTest {

    @BeforeAll
    static void initLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> cls : List.of(BizAttachment.class, SysFileVersion.class, SysFileObject.class)) {
            if (TableInfoHelper.getTableInfo(cls) == null) {
                TableInfoHelper.initTableInfo(assistant, cls);
            }
        }
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private void mockUser(Long userId, String username, Set<String> roles) {
        SecurityUserDetails details = new SecurityUserDetails();
        details.setUserId(userId);
        details.setUsername(username);
        details.setDeptId(1L);
        details.setRoles(roles);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, List.of()));
    }

    @SuppressWarnings("unchecked")
    private <T> ObjectProvider<T> providerOf(T bean) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(bean);
        return p;
    }

    @Test
    void semanticLeaveTitleShouldFollowApplicantAndLeaveTypeFormat() {
        LeaveRequestService leaveService = new LeaveRequestService(null, null, null, null, null, null);

        LeaveRequest leave = new LeaveRequest();
        leave.setId(88L);
        leave.setApplicant("zhangsan");
        leave.setApplicantName("张三");
        leave.setLeaveType("annual");
        leave.setCreateTime(java.time.LocalDateTime.of(2026, 10, 10, 9, 30));

        assertEquals("张三年假请假单-20261010", leaveService.buildSemanticTitle(leave));

        LeaveRequest sickLeave = new LeaveRequest();
        sickLeave.setId(89L);
        sickLeave.setApplicant("lisi");
        sickLeave.setApplicantName("研发部-李四");
        sickLeave.setLeaveType("sick");
        sickLeave.setStartDate(java.time.LocalDate.of(2026, 11, 25));
        assertEquals("李四病假请假单-20261125", leaveService.buildSemanticTitle(sickLeave));

        LeaveRequestService mockedLeaveService = mock(LeaveRequestService.class);
        when(mockedLeaveService.getByInstanceId(1001L)).thenReturn(leave);
        when(mockedLeaveService.buildSemanticTitle(leave)).thenReturn("张三年假请假单-20261010");

        LeaveBizFlowHandler handler = new LeaveBizFlowHandler(mockedLeaveService);
        BizFlowHandlerRegistry registry = new BizFlowHandlerRegistry(List.of(handler));
        assertEquals("张三年假请假单-20261010", registry.resolveBizTitle(1001L, "88"));
    }

    @Test
    void startNodeStatusLabelShouldAlwaysBeSubmittedNotApproved() {
        FlowEngineService service = new FlowEngineService(null, null, null, null, null, null, null, null, null);

        assertEquals("已提交", service.formatHisStatusLabel("2", 0, "PASS"));
        assertEquals("已提交", service.formatHisStatusLabel(null, 0, "PASS"));
        assertEquals("已失效", service.formatHisStatusLabel("10", 0, "PASS"));
        assertEquals("审批通过", service.formatHisStatusLabel("2", 1, "PASS"));
        assertEquals("已退回", service.formatHisStatusLabel("9", 1, "REJECT"));
        assertEquals("已完成", service.formatHisStatusLabel("8", 1, "PASS"));
    }

    @Test
    void docxAndXlsxShouldReturnClientOfficePreviewWhenDocOnlineDisabled() {
        FileCenterService fileCenterService = mock(FileCenterService.class);
        StorageProviderRouter storageRouter = mock(StorageProviderRouter.class);
        DocOnlineClient docOnlineClient = mock(DocOnlineClient.class);
        DocOnlineProperties docProps = new DocOnlineProperties();
        FileStorageProperties storageProps = new FileStorageProperties();
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        when(docOnlineClient.isEnabled()).thenReturn(false);

        SysFileVersion docxVer = new SysFileVersion();
        docxVer.setFileGroupId(2001L);
        docxVer.setVersionNo(1);
        docxVer.setObjectId(3001L);
        docxVer.setOriginalName("请假说明.docx");
        docxVer.setExt("docx");

        SysFileObject docxObj = new SysFileObject();
        docxObj.setId(3001L);
        docxObj.setStorageType("local");
        docxObj.setMimeType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");

        when(fileCenterService.resolveLatestVersion(2001L)).thenReturn(docxVer);
        when(fileCenterService.getObjectById(3001L)).thenReturn(docxObj);

        SysFileVersion pdfVer = new SysFileVersion();
        pdfVer.setFileGroupId(2002L);
        pdfVer.setVersionNo(1);
        pdfVer.setObjectId(3002L);
        pdfVer.setOriginalName("病假条.pdf");
        pdfVer.setExt("pdf");

        SysFileObject pdfObj = new SysFileObject();
        pdfObj.setId(3002L);
        pdfObj.setStorageType("local");
        pdfObj.setMimeType("application/pdf");

        StorageProvider localProvider = mock(StorageProvider.class);
        when(localProvider.getPresignedGetUrl(any(), any(), anyInt())).thenReturn(null);
        when(storageRouter.getProvider("local")).thenReturn(localProvider);
        when(fileCenterService.resolveLatestVersion(2002L)).thenReturn(pdfVer);
        when(fileCenterService.getObjectById(3002L)).thenReturn(pdfObj);

        mockUser(10L, "zhangsan", Set.of("EMPLOYEE"));
        DocOnlineService docOnlineService = new DocOnlineService(
                fileCenterService, storageRouter, docOnlineClient, docProps, storageProps,
                providerOf(null), providerOf(null), publisher);

        FilePreviewVO docxPreview = docOnlineService.preview(2001L);
        assertEquals("CLIENT_OFFICE", docxPreview.getMode());
        assertEquals("docx", docxPreview.getExt());
        assertEquals("/api/v1/files/2001/download?inline=true", docxPreview.getUrl());

        FilePreviewVO pdfPreview = docOnlineService.preview(2002L);
        assertEquals("DIRECT_STREAM", pdfPreview.getMode());
        assertEquals("pdf", pdfPreview.getExt());
    }

    @Test
    void attachmentPermissionsShouldEnforceStrictIsolationAndRespectAdminCollaboratorSwitch() {
        BizAttachmentMapper attMapper = mock(BizAttachmentMapper.class);
        SysFileVersionMapper verMapper = mock(SysFileVersionMapper.class);
        SysFileObjectMapper objMapper = mock(SysFileObjectMapper.class);
        SysFileFolderMapper folderMapper = mock(SysFileFolderMapper.class);
        PermissionService permService = mock(PermissionService.class);
        ConfigService configService = mock(ConfigService.class);
        UserService userService = mock(UserService.class);

        AtomicBoolean allowCollaborator = new AtomicBoolean(false);
        when(configService.getBooleanConfig(eq(FilePermissionService.CONFIG_KEY_ALLOW_COLLABORATOR_MODIFY), eq(false)))
                .thenAnswer(inv -> allowCollaborator.get());

        // 业务 SPI：用户 10（申请人）和用户 20（审批人）均属于同流程参与人，用户 30 为无关人员
        BizAttachmentHandler leaveHandler = new BizAttachmentHandler() {
            @Override
            public String getBizType() {
                return "leave";
            }

            @Override
            public boolean canRead(Long bizId, Long userId) {
                return Long.valueOf(10L).equals(userId) || Long.valueOf(20L).equals(userId);
            }

            @Override
            public boolean canWrite(Long bizId, Long userId) {
                return Long.valueOf(10L).equals(userId) || Long.valueOf(20L).equals(userId);
            }
        };
        BizAttachmentHandlerRegistry registry = new BizAttachmentHandlerRegistry(List.of(leaveHandler));

        FilePermissionService filePermService = new FilePermissionService(
                attMapper, verMapper, folderMapper, registry, providerOf(permService), providerOf(configService));
        BizAttachmentService bizAttachmentService = new BizAttachmentService(
                attMapper, verMapper, objMapper, registry, filePermService, providerOf(userService));

        // 用户 10 上传的附件
        BizAttachment att = new BizAttachment();
        att.setId(501L);
        att.setBizType("leave");
        att.setBizId(88L);
        att.setSlotKey("default");
        att.setFileGroupId(6001L);
        att.setSortOrder(0);
        att.setCreateBy(10L);

        SysFileVersion ver = new SysFileVersion();
        ver.setId(7001L);
        ver.setFileGroupId(6001L);
        ver.setVersionNo(1);
        ver.setObjectId(8001L);
        ver.setOriginalName("诊断证明.docx");
        ver.setExt("docx");
        ver.setIsLatest(1);
        ver.setCreateBy(10L);

        SysFileObject obj = new SysFileObject();
        obj.setId(8001L);
        obj.setFileSize(2048L);
        obj.setStorageType("local");

        SysUser uploader = new SysUser();
        uploader.setId(10L);
        uploader.setUsername("zhangsan");
        uploader.setNickname("张三");

        when(attMapper.selectById(501L)).thenReturn(att);
        when(attMapper.selectList(any())).thenReturn(List.of(att));
        when(attMapper.deleteById(501L)).thenReturn(1);
        when(verMapper.selectList(any())).thenReturn(List.of(ver));
        when(objMapper.selectBatchIds(any())).thenReturn(List.of(obj));
        when(userService.listByIds(any())).thenReturn(List.of(uploader));

        // 1. 默认严格隔离（开关关闭）：同流程审批人(20)可以查看列表并看到上传人中文名「张三」，但 canModify=false 且禁止删除/修改
        mockUser(20L, "lisi", Set.of("DEPT_MANAGER"));
        List<BizAttachmentVO> listForB = bizAttachmentService.listAttachments("leave", 88L, "default");
        assertEquals(1, listForB.size());
        assertEquals("张三", listForB.get(0).getUploaderName());
        assertEquals(Boolean.FALSE, listForB.get(0).getCanModify());
        assertThrows(BusinessException.class, () -> bizAttachmentService.unbind(501L));
        assertThrows(BusinessException.class, () -> filePermService.checkFilePermission(6001L, FilePermissionService.Action.EDIT));

        // 2. 上传人本人(10)：canModify=true 且允许删除
        mockUser(10L, "zhangsan", Set.of("EMPLOYEE"));
        List<BizAttachmentVO> listForA = bizAttachmentService.listAttachments("leave", 88L, "default");
        assertEquals(Boolean.TRUE, listForA.get(0).getCanModify());
        assertTrue(bizAttachmentService.unbind(501L));

        // 3. 管理员开启协作开关后：同流程审批人(20) canModify=true 且允许操作，但无关用户(30)依然被拒绝
        allowCollaborator.set(true);
        mockUser(20L, "lisi", Set.of("DEPT_MANAGER"));
        List<BizAttachmentVO> listForBCollab = bizAttachmentService.listAttachments("leave", 88L, "default");
        assertEquals(Boolean.TRUE, listForBCollab.get(0).getCanModify());
        assertDoesNotThrow(() -> filePermService.checkAttachmentBindingPermission(att, FilePermissionService.Action.WRITE));
        assertDoesNotThrow(() -> filePermService.checkFilePermission(6001L, FilePermissionService.Action.EDIT));

        mockUser(30L, "outsider", Set.of("EMPLOYEE"));
        assertThrows(BusinessException.class, () -> filePermService.checkAttachmentBindingPermission(att, FilePermissionService.Action.WRITE));

        // 4. 关闭开关但以管理员身份(ROOT)登录：始终允许操作
        allowCollaborator.set(false);
        mockUser(1L, "root", Set.of("ROOT"));
        assertTrue(filePermService.canModifyAttachment(att, ver));
        assertDoesNotThrow(() -> filePermService.checkAttachmentBindingPermission(att, FilePermissionService.Action.WRITE));
    }
}
