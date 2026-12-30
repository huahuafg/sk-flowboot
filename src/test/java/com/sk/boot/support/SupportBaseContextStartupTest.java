package com.sk.boot.support;

import com.sk.boot.flowengine.model.dto.FlowStartDTO;
import com.sk.boot.flowengine.service.FlowEngineService;
import com.sk.boot.framework.security.model.AuthenticationToken;
import com.sk.boot.framework.security.model.SecurityUserDetails;
import com.sk.boot.framework.security.token.TokenManager;
import com.sk.boot.support.file.controller.FileCenterController;
import com.sk.boot.support.file.service.DocOnlineClient;
import com.sk.boot.support.file.service.DocOnlineService;
import com.sk.boot.support.file.spi.BizAttachmentHandlerRegistry;
import com.sk.boot.support.message.controller.MessageCenterController;
import com.sk.boot.support.message.service.MessageCenterService;
import com.sk.boot.support.print.controller.PrintController;
import com.sk.boot.support.print.service.PrintEngineService;
import com.sk.boot.support.print.spi.PrintDataProviderRegistry;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.entity.Instance;
import org.dromara.warm.flow.core.entity.Task;
import org.dromara.warm.flow.core.entity.User;
import org.dromara.warm.flow.core.enums.UserType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Spring Boot 4 / Jackson 3 容器启动与真实 JWT 链路权限拦截集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class SupportBaseContextStartupTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TokenManager tokenManager;

    @Autowired
    private FileCenterController fileCenterController;

    @Autowired
    private DocOnlineClient docOnlineClient;

    @Autowired
    private DocOnlineService docOnlineService;

    @Autowired
    private PrintController printController;

    @Autowired
    private PrintEngineService printEngineService;

    @Autowired
    private MessageCenterController messageCenterController;

    @Autowired
    private MessageCenterService messageCenterService;

    @Autowired
    @Qualifier("messageTaskExecutor")
    private Executor messageTaskExecutor;

    @Autowired
    @Qualifier("fileMigrationExecutor")
    private Executor fileMigrationExecutor;

    @Autowired
    private BizAttachmentHandlerRegistry bizAttachmentHandlerRegistry;

    @Autowired
    private PrintDataProviderRegistry printDataProviderRegistry;

    @Autowired
    private FlowEngineService flowEngineService;

    @Test
    @DisplayName("Spring Boot 4 容器正常装配全部底座 Bean 与独立线程池")
    void contextShouldLoadAllSupportBaseBeans() {
        assertNotNull(fileCenterController);
        assertNotNull(docOnlineClient);
        assertNotNull(docOnlineService);
        assertNotNull(printController);
        assertNotNull(printEngineService);
        assertNotNull(messageCenterController);
        assertNotNull(messageCenterService);
        assertNotNull(messageTaskExecutor);
        assertNotNull(fileMigrationExecutor);
        assertNotNull(bizAttachmentHandlerRegistry.findByBizType("leave").orElse(null), "请假附件 SPI 应已注册");
        assertNotNull(printDataProviderRegistry.findByBizType("leave").orElse(null), "请假打印数据源 SPI 应已注册");
    }

    @Test
    @DisplayName("普通员工携带真实 JWT 访问打印模板管理与消息投递运维接口应返回 403")
    void normalUserShouldReceive403ForAdminEndpoints() throws Exception {
        SecurityUserDetails employee = new SecurityUserDetails();
        employee.setUserId(99999L);
        employee.setUsername("test_employee");
        employee.setDeptId(1L);
        employee.setRoles(Set.of("EMPLOYEE"));
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                employee, null, List.of(new SimpleGrantedAuthority("ROLE_EMPLOYEE")));
        AuthenticationToken token = tokenManager.generateToken(auth);
        String bearer = "Bearer " + token.getAccessToken();

        mockMvc.perform(get("/api/v1/print/templates").header("Authorization", bearer))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/messages/deliveries").header("Authorization", bearer))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/messages/templates").header("Authorization", bearer))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/messages/deliveries/1/retry").header("Authorization", bearer))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("请假流程动态办理人、多部门隔离、总经办兜底、并行预览与真实建单全链路验证")
    void leaveFlowDynamicHandlerAndEndpointsShouldWorkEndToEnd() throws Exception {
        String flowCode = "F-202608-00001";

        // 1. 需求一部员工-李四(userId=5, deptId=2) 预览请假2天 -> 必须命中研发部主管张三(user:4)，不串总经办
        String lisiBearer = buildBearer(5L, "dept_member", 2L, Set.of("DEPT_MEMBER"), List.of("ROLE_DEPT_MEMBER"));
        mockMvc.perform(get("/api/v1/flow/start-permission").param("flowCode", flowCode).header("Authorization", lisiBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasPermission").value(true));

        mockMvc.perform(post("/api/v1/flow/preview-next-nodes")
                        .header("Authorization", lisiBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flowCode\":\"F-202608-00001\",\"variables\":{\"days\":2}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].nodeCode").value("N-A-00003"))
                .andExpect(jsonPath("$.data[0].handlers[0].id").value("user:4"));

        // 2. Qa质量管理员工-王箐(userId=6, deptId=3) 预览请假2天 -> 同样沿父部门树命中研发组长张三(user:4)
        String qaBearer = buildBearer(6L, "employee", 3L, Set.of("EMPLOYEE"), List.of("ROLE_EMPLOYEE"));
        mockMvc.perform(post("/api/v1/flow/preview-next-nodes")
                        .header("Authorization", qaBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flowCode\":\"F-202608-00001\",\"variables\":{\"days\":2}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].handlers[0].id").value("user:4"));

        // 3. 研发部主管本人-张三(userId=4, deptId=1) 预览请假2天 -> 自动向上汇报至总经办陈大山(user:10)
        String mgrBearer = buildBearer(4L, "dept_manager", 1L, Set.of("DEPT_MANAGER"), List.of("ROLE_DEPT_MANAGER"));
        mockMvc.perform(post("/api/v1/flow/preview-next-nodes")
                        .header("Authorization", mgrBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flowCode\":\"F-202608-00001\",\"variables\":{\"days\":2}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].handlers[0].id").value("user:10"));

        // 4. 扁平直管部门-行政欧阳路(userId=9, deptId=4) 请假2天汇报给总经办(user:10)，请假5天走HR审批(user:9)
        String hrBearer = buildBearer(9L, "admin_user", 4L, Set.of("DEPT_MEMBER"), List.of("ROLE_DEPT_MEMBER"));
        mockMvc.perform(post("/api/v1/flow/preview-next-nodes")
                        .header("Authorization", hrBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flowCode\":\"F-202608-00001\",\"variables\":{\"days\":2}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].handlers[0].id").value("user:10"));

        mockMvc.perform(post("/api/v1/flow/preview-next-nodes")
                        .header("Authorization", hrBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flowCode\":\"F-202608-00001\",\"variables\":{\"days\":5}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].nodeCode").value("N-A-00004"))
                .andExpect(jsonPath("$.data[0].handlers[0].id").value("user:9"));

        // 5. 并行逗号拼接 nodeCode 预览兼容性验证
        mockMvc.perform(post("/api/v1/flow/preview-next-nodes")
                        .header("Authorization", lisiBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flowCode\":\"F-202608-00001\",\"nodeCode\":\"N-A-00006,N-A-00007\",\"variables\":{\"days\":2}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        // 6. 设计器五页签与子部门树聚合筛选验证（root 超管调用 /warm-flow/**）
        String rootBearer = buildBearer(1L, "root", 1L, Set.of("ROOT"), List.of("ROLE_ROOT"));
        mockMvc.perform(get("/warm-flow/handler-type").header("Authorization", rootBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(5));

        mockMvc.perform(get("/warm-flow/handler-result")
                        .param("handlerType", "用户")
                        .param("groupId", "1")
                        .header("Authorization", rootBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.handlerAuths.total").value(4)); // 研发部(2人) + 需求一部(1人) + Qa质量管理(1人)

        // 7. 真实发起流程并验证 Warm-Flow 任务办理人与抄送解析，验证后立即无痕清理
        Instance created = null;
        try {
            SecurityUserDetails lisiDetails = new SecurityUserDetails();
            lisiDetails.setUserId(5L);
            lisiDetails.setUsername("dept_member");
            lisiDetails.setDeptId(2L);
            lisiDetails.setRoles(Set.of("DEPT_MEMBER"));
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(lisiDetails, null, List.of(new SimpleGrantedAuthority("ROLE_DEPT_MEMBER"))));

            FlowStartDTO startDTO = new FlowStartDTO();
            startDTO.setFlowCode(flowCode);
            startDTO.setBusinessId("VERIFY-" + System.currentTimeMillis());
            startDTO.setHandler("5");
            startDTO.setVariables(Map.of("days", 2.0));
            startDTO.setMessage("自动化全链路验证");

            created = flowEngineService.startFlow(startDTO);
            assertNotNull(created);
            assertEquals("N-A-00003", created.getNodeCode());

            List<Task> tasks = FlowEngine.taskService().getByInsId(created.getId());
            assertEquals(1, tasks.size());
            List<User> taskUsers = FlowEngine.userService().list(
                    FlowEngine.newUser().setAssociated(tasks.get(0).getId()).setType(UserType.APPROVAL.getKey()));
            assertEquals(1, taskUsers.size());
            assertEquals("user:4", taskUsers.get(0).getProcessedBy(), "需求一部李四发起后，部门经理审批待办必须精准派给研发组长张三(user:4)");
        } finally {
            SecurityContextHolder.clearContext();
            if (created != null && created.getId() != null) {
                flowEngineService.resetInstanceForAdmin(created.getId());
            }
        }
    }

    private String buildBearer(Long userId, String username, Long deptId, Set<String> roles, List<String> authorities) {
        SecurityUserDetails user = new SecurityUserDetails();
        user.setUserId(userId);
        user.setUsername(username);
        user.setDeptId(deptId);
        user.setRoles(roles);
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                user, null, authorities.stream().map(SimpleGrantedAuthority::new).toList());
        AuthenticationToken token = tokenManager.generateToken(auth);
        return "Bearer " + token.getAccessToken();
    }
}
