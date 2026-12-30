package com.sk.boot.flowengine;

import com.sk.boot.biz.leave.controller.LeaveRequestController;
import com.sk.boot.biz.leave.flow.LeaveBizFlowHandler;
import com.sk.boot.biz.leave.mapper.LeaveRequestMapper;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import com.sk.boot.biz.leave.service.LeaveRequestService;
import com.sk.boot.codegen.controller.CodegenController;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.Result;
import com.sk.boot.flowengine.controller.FlowController;
import com.sk.boot.flowengine.controller.FlowFormConfigController;
import com.sk.boot.flowengine.designer.controller.WarmFlowController;
import com.sk.boot.flowengine.designer.service.impl.FormPathServiceImpl;
import com.sk.boot.flowengine.designer.service.impl.ListenerListServiceImpl;
import com.sk.boot.flowengine.model.dto.FlowActionDTO;
import com.sk.boot.flowengine.model.dto.FlowApproveDTO;
import com.sk.boot.flowengine.model.dto.FlowStartDTO;
import com.sk.boot.flowengine.service.*;
import com.sk.boot.flowengine.spi.BizFlowHandlerRegistry;
import com.sk.boot.framework.security.model.SecurityUserDetails;
import com.sk.boot.framework.security.port.PermissionPort;
import com.sk.boot.framework.security.service.PermissionService;
import com.sk.boot.system.controller.LogController;
import com.sk.boot.trail.controller.AuditController;
import org.dromara.warm.flow.core.entity.Instance;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 流程引擎安全加固与业务解耦回归测试
 */
class FlowEngineSecurityAndDecouplingTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void mockLoginUser(Long userId, String username, Set<String> roles) {
        SecurityUserDetails details = new SecurityUserDetails();
        details.setUserId(userId);
        details.setUsername(username);
        details.setRoles(roles);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(details, null, List.of());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    /* ==================== 1. 业务与流程解耦验证 ==================== */

    @Test
    @DisplayName("flowengine 公共包下不应存在对 biz.leave 或 LeaveRequest 的任何硬编码引用")
    void flowEnginePackageMustNotDependOnLeaveBusiness() throws Exception {
        Path flowEngineDir = Path.of("src/main/java/com/sk/boot/flowengine");
        assertTrue(Files.isDirectory(flowEngineDir), "flowengine 目录应存在");

        try (Stream<Path> paths = Files.walk(flowEngineDir)) {
            List<String> violations = paths
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        try {
                            return Files.readAllLines(p).stream()
                                    .map(String::trim)
                                    .filter(line -> !line.startsWith("*") && !line.startsWith("//") && !line.startsWith("/*"))
                                    .anyMatch(line -> line.contains("com.sk.boot.biz.leave")
                                            || line.contains("LeaveRequest")
                                            || line.contains("LeaveNodeListener"));
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    })
                    .map(Path::toString)
                    .toList();
            assertTrue(violations.isEmpty(), "flowengine 包中发现请假业务耦合文件: " + violations);
        }
    }

    @Test
    @DisplayName("SPI 注册中心应动态聚合请假业务摘要、设计器表单路径与节点监听器")
    void spiRegistryShouldResolveLeaveLabelFormsAndListenersDynamically() {
        LeaveRequestService leaveService = mock(LeaveRequestService.class);
        LeaveRequest leave = new LeaveRequest();
        leave.setId(101L);
        leave.setFlowInstanceId(888L);
        when(leaveService.getByInstanceId(888L)).thenReturn(leave);

        LeaveBizFlowHandler handler = new LeaveBizFlowHandler(leaveService);
        BizFlowHandlerRegistry registry = new BizFlowHandlerRegistry(List.of(handler));

        // 1. 单据摘要解析 + 未命中兜底
        assertEquals("请假单 #101", registry.resolveBusinessLabel(888L, "101"));
        assertEquals("业务单 #99", registry.resolveBusinessLabel(999L, "99"));

        // 2. 设计器表单路径动态聚合
        FormPathServiceImpl formPathService = new FormPathServiceImpl(registry);
        assertTrue(formPathService.queryFormPath().stream().anyMatch(t -> "oa_leave".equals(t.getId())));

        // 3. 设计器监听器列表动态聚合
        ListenerListServiceImpl listenerListService = new ListenerListServiceImpl(registry);
        assertTrue(listenerListService.listenerList().stream()
                .anyMatch(l -> l.getPath().equals("com.sk.boot.biz.leave.listener.LeaveNodeListener")));
    }

    /* ==================== 2. 表单配置防任意表列篡改验证 ==================== */

    @Test
    @DisplayName("FlowFormConfigService 应拒绝系统表枚举和系统表绑定（封堵任意表写入提权）")
    void formConfigShouldBlockProtectedTables() {
        assertFalse(FlowFormConfigService.isAllowedBusinessTable("sys_user"));
        assertFalse(FlowFormConfigService.isAllowedBusinessTable("flow_definition"));
        assertFalse(FlowFormConfigService.isAllowedBusinessTable("flw_task"));
        assertFalse(FlowFormConfigService.isAllowedBusinessTable("workflow_form"));
        assertFalse(FlowFormConfigService.isAllowedBusinessTable("gen_table"));
        assertFalse(FlowFormConfigService.isAllowedBusinessTable("audit_operation"));
        assertFalse(FlowFormConfigService.isAllowedBusinessTable("biz_leave; DROP TABLE sys_user"));
        assertTrue(FlowFormConfigService.isAllowedBusinessTable("biz_leave_request"));

        FlowFormConfigService service = new FlowFormConfigService(null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.listTableColumns("sys_user"));

        FlowFormConfigService.SaveConfigRequest malicious = new FlowFormConfigService.SaveConfigRequest(
                "F-202608-00001", "恶意绑定", "sys_user", null,
                "sys_user.status", "sys_user.password", null, List.of());
        assertThrows(IllegalArgumentException.class, () -> service.saveConfig(malicious));
    }

    /* ==================== 3. 控制层权限注解与角色校验矩阵 ==================== */

    @Test
    @DisplayName("PermissionService.hasAnyRole 应正确区分 ROOT、ADMIN、flow_admin 与普通用户")
    void permissionServiceHasAnyRoleShouldWorkCorrectly() {
        PermissionService ss = new PermissionService(mock(PermissionPort.class));

        mockLoginUser(1L, "root", Set.of("ROOT"));
        assertTrue(ss.hasAnyRole("ADMIN", "flow_admin"));

        mockLoginUser(2L, "flowMgr", Set.of("flow_admin"));
        assertTrue(ss.hasAnyRole("ADMIN", "flow_admin"));

        mockLoginUser(3L, "normalUser", Set.of("USER"));
        assertFalse(ss.hasAnyRole("ADMIN", "flow_admin"));
    }

    @Test
    @DisplayName("关键管理接口必须声明 @PreAuthorize 注解")
    void adminEndpointsMustHavePreAuthorizeAnnotations() throws Exception {
        // FlowController 定义管理与实例管理端点
        for (String methodName : List.of("nextFlowCode", "adminInstances", "adminReset",
                "defList", "defDetail", "defPublish", "defUnPublish", "defActive",
                "defInactive", "defCopy", "defRemove", "defExport")) {
            Method m = findMethodByName(FlowController.class, methodName);
            assertNotNull(m.getAnnotation(PreAuthorize.class),
                    "FlowController." + methodName + " 缺少 @PreAuthorize");
        }

        // FlowFormConfigController 写/查表结构端点
        for (String methodName : List.of("tables", "columns", "saveConfig", "deleteConfig")) {
            Method m = findMethodByName(FlowFormConfigController.class, methodName);
            assertNotNull(m.getAnnotation(PreAuthorize.class),
                    "FlowFormConfigController." + methodName + " 缺少 @PreAuthorize");
        }

        // WarmFlowController 设计器端点
        for (String methodName : List.of("saveJson", "queryDef", "handlerResult",
                "getFormContent", "saveFormContent", "nodeExt", "listenerList")) {
            Method m = findMethodByName(WarmFlowController.class, methodName);
            assertNotNull(m.getAnnotation(PreAuthorize.class),
                    "WarmFlowController." + methodName + " 缺少 @PreAuthorize");
        }

        // 外围管理控制器
        assertNotNull(CodegenController.class.getAnnotation(PreAuthorize.class), "CodegenController 缺少 @PreAuthorize");
        assertNotNull(AuditController.class.getAnnotation(PreAuthorize.class), "AuditController 缺少 @PreAuthorize");
        assertNotNull(findMethodByName(LogController.class, "getLogPage").getAnnotation(PreAuthorize.class),
                "LogController.getLogPage 缺少 @PreAuthorize");
    }

    /* ==================== 4. 防伪造 handler、防 IDOR、防跨 bizId 篡改、防按钮绕过 ==================== */

    @Test
    @DisplayName("FlowController 应强制覆写伪造 handler、拦截 IDOR 读取与未授权节点按钮操作")
    void flowControllerShouldEnforceSecurityControls() {
        mockLoginUser(42L, "alice", Set.of("USER"));

        FlowTaskFacade facade = mock(FlowTaskFacade.class);
        FlowEngineService engine = mock(FlowEngineService.class);
        FlowController controller = new FlowController(
                facade, engine, mock(FlowFieldPermissionService.class),
                mock(CarbonCopyService.class), mock(FlowCodeService.class));

        // 1. 伪造 handler="1" 必须被强制覆写为当前用户 "42"
        FlowStartDTO startDTO = new FlowStartDTO();
        startDTO.setBusinessId("10");
        startDTO.setFlowCode("F-202608-00001");
        startDTO.setHandler("1");
        controller.startFlow(startDTO);
        assertEquals("42", startDTO.getHandler());
        verify(facade).start(startDTO);

        // 2. IDOR 拦截：无权查看他人实例
        when(engine.checkInstanceReadPermission(999L)).thenReturn(false);
        assertNotEquals("00000", controller.instanceDetail(999L).getCode());
        assertNotEquals("00000", controller.instanceTrace(999L).getCode());
        assertNotEquals("00000", controller.rejectPreview(999L, null).getCode());
        assertNotEquals("00000", controller.nextNodes(999L, null, null).getCode());

        // 3. 节点按钮权限拦截：虽然是办理人，但节点未开启转办("3")/终止("8")
        FlowApproveDTO transferDTO = new FlowApproveDTO();
        transferDTO.setTaskId(100L);
        transferDTO.setInstanceId(200L);
        transferDTO.setHandler("1");
        when(engine.checkTaskHandlerPermission(100L, 200L)).thenReturn(true);
        when(engine.checkNodeActionPermission(100L, 200L, "3")).thenReturn(false);
        Result<?> transferRes = controller.transfer(transferDTO);
        assertEquals("42", transferDTO.getHandler());
        assertNotEquals("00000", transferRes.getCode());
        verify(facade, never()).transfer(any());
    }

    @Test
    @DisplayName("AbstractBizFlowController 应拦截无权限 terminate、跨 bizId 篡改与 IDOR 读取")
    void bizFlowControllerShouldBlockCrossBizTamperingAndUnauthorizedTerminate() {
        mockLoginUser(42L, "alice", Set.of("USER"));

        LeaveRequestService leaveService = mock(LeaveRequestService.class);
        FlowEngineService engine = mock(FlowEngineService.class);
        LeaveRequestController controller = new LeaveRequestController(leaveService, engine);

        // 1. 跨 bizId 篡改拦截：taskId 属于 A，却试图修改 bizId=999
        FlowApproveDTO dto = new FlowApproveDTO();
        dto.setTaskId(100L);
        dto.setInstanceId(200L);
        dto.setHandler("1");
        when(leaveService.verifyBizInstanceBinding(999L, 100L, 200L)).thenReturn(false);
        Result<?> approveRes = controller.approve(dto, 999L);
        assertEquals("42", dto.getHandler());
        assertNotEquals("00000", approveRes.getCode());
        verify(leaveService, never()).approve(any(), any());

        // 2. terminate 无权限拦截（修复原漏校验缺陷）
        FlowActionDTO termDTO = new FlowActionDTO();
        termDTO.setInstanceId(200L);
        when(leaveService.verifyBizInstanceBinding(50L, null, 200L)).thenReturn(true);
        when(engine.isFlowAdmin()).thenReturn(false);
        when(engine.checkInstanceHandlerPermission(200L)).thenReturn(false);
        Result<?> termRes = controller.terminate(termDTO, 50L);
        assertNotEquals("00000", termRes.getCode());
        verify(leaveService, never()).terminate(any(), any());

        // 3. IDOR 单据读取拦截
        LeaveRequest othersLeave = new LeaveRequest();
        othersLeave.setId(77L);
        othersLeave.setFlowInstanceId(777L);
        othersLeave.setApplicant("bob");
        when(leaveService.getById(77L)).thenReturn(othersLeave);
        when(leaveService.isOwner(othersLeave)).thenReturn(false);
        when(leaveService.getFlowInstanceId(othersLeave)).thenReturn(777L);
        when(engine.checkInstanceReadPermission(777L)).thenReturn(false);
        assertNotEquals("00000", controller.getById(77L).getCode());
    }

    /* ==================== 5. 请假发起归属校验与审计存证 ==================== */

    @Test
    @DisplayName("LeaveRequestService.startFlow 应阻止篡改他人草稿/非草稿重发，且发起必须走 FlowTaskFacade 存证")
    void leaveStartFlowShouldValidateOwnershipAndUseFacade() {
        mockLoginUser(42L, "alice", Set.of("USER"));

        LeaveRequestMapper mapper = mock(LeaveRequestMapper.class);
        FlowTaskFacade facade = mock(FlowTaskFacade.class);
        FlowBizSyncService syncService = mock(FlowBizSyncService.class);
        LeaveRequestService service = new LeaveRequestService(mapper, facade, syncService, null, null, null);

        // 1. 禁止覆盖他人草稿
        LeaveRequest bobDraft = new LeaveRequest();
        bobDraft.setId(10L);
        bobDraft.setApplicant("bob");
        bobDraft.setStatus(0);
        when(mapper.selectById(10L)).thenReturn(bobDraft);

        LeaveRequest attackReq = new LeaveRequest();
        attackReq.setId(10L);
        assertThrows(BusinessException.class, () -> service.startFlow(attackReq));

        // 2. 禁止对已审批中/已通过的单据重发
        LeaveRequest aliceApproved = new LeaveRequest();
        aliceApproved.setId(11L);
        aliceApproved.setApplicant("alice");
        aliceApproved.setStatus(2);
        when(mapper.selectById(11L)).thenReturn(aliceApproved);

        LeaveRequest restartReq = new LeaveRequest();
        restartReq.setId(11L);
        assertThrows(BusinessException.class, () -> service.startFlow(restartReq));

        // 3. 正常新建发起：必须走 FlowTaskFacade.start（确保审计哈希链存证）
        Instance mockInst = mock(Instance.class);
        when(mockInst.getId()).thenReturn(5001L);
        when(syncService.resolveFlowCodeByMainTable("biz_leave_request", null)).thenReturn("F-202608-00001");
        when(facade.start(any(FlowStartDTO.class))).thenReturn(mockInst);
        when(mapper.insert(any(LeaveRequest.class))).thenAnswer(inv -> {
            LeaveRequest arg = inv.getArgument(0);
            arg.setId(99L);
            return 1;
        });

        LeaveRequest newReq = new LeaveRequest();
        newReq.setDays(BigDecimal.valueOf(2));
        newReq.setReason("年假");
        LeaveRequest started = service.startFlow(newReq);

        assertEquals(5001L, started.getFlowInstanceId());
        assertEquals(1, started.getStatus());
        verify(facade, times(1)).start(argThat(dto ->
                "F-202608-00001".equals(dto.getFlowCode())
                        && "99".equals(dto.getBusinessId())
                        && "42".equals(dto.getHandler())));
    }

    private Method findMethodByName(Class<?> clazz, String name) {
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equals(name)) {
                return m;
            }
        }
        fail("未找到方法: " + clazz.getSimpleName() + "." + name);
        return null;
    }
}
