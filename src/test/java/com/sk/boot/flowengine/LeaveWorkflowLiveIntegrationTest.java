package com.sk.boot.flowengine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sk.boot.biz.leave.mapper.LeaveRequestMapper;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import com.sk.boot.framework.security.model.SecurityUserDetails;
import com.sk.boot.framework.security.token.TokenManager;
import jakarta.servlet.Filter;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.entity.HisTask;
import org.dromara.warm.flow.core.entity.Instance;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 请假业务完整全生命周期实测（从草稿/发起 → 部门经理 → 并行(财务+直属领导) → 包容(行政+总经理) → 结束归档），
 * 同时在每个节点真实调用详情、轨迹、流程图、字段权限、抄送、消息、已办，以及控制层权限与防越权校验。
 */
@SpringBootTest
@ActiveProfiles("dev")
class LeaveWorkflowLiveIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter springSecurityFilterChain;

    @Autowired
    private TokenManager tokenManager;

    @Autowired
    private LeaveRequestMapper leaveRequestMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private MockMvc mockMvc() {
        return MockMvcBuilders.webAppContextSetup(context)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    private String bearerToken(Long userId, String username, Long deptId, Set<String> roles) {
        SecurityUserDetails details = new SecurityUserDetails();
        details.setUserId(userId);
        details.setUsername(username);
        details.setDeptId(deptId);
        details.setRoles(roles);
        Authentication auth = new UsernamePasswordAuthenticationToken(details, null, List.of());
        return "Bearer " + tokenManager.generateToken(auth).getAccessToken();
    }

    @Test
    @DisplayName("完整请假业务全生命周期实测（发起→5个审批节点全走完→结束归档 + 详情/流程图/抄送/权限防线）")
    void fullLeaveLifecycleFromStartToEndTest() throws Exception {
        MockMvc mvc = mockMvc();

        String adminToken   = bearerToken(2L,  "admin",        1L, Set.of("ADMIN", "flow_admin"));
        String managerToken = bearerToken(4L,  "dept_manager", 1L, Set.of("DEPT_MANAGER"));
        String memberToken  = bearerToken(5L,  "dept_member",  1L, Set.of("DEPT_MEMBER"));
        String hrToken      = bearerToken(6L,  "employee",     2L, Set.of("EMPLOYEE"));
        String financeToken = bearerToken(8L,  "finance_user", 3L, Set.of("EMPLOYEE"));
        String xzToken      = bearerToken(9L,  "admin_user",   4L, Set.of("DEPT_MEMBER"));
        String gmToken      = bearerToken(10L, "gm_user",      5L, Set.of("DEPT_MANAGER"));

        // ========== A. 控制层访问权限校验 ==========
        mvc.perform(get("/api/v1/logs")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/flow/def/list").header(HttpHeaders.AUTHORIZATION, memberToken))
                .andExpect(status().isForbidden())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("权限不足")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("角色管理")));
        mvc.perform(get("/api/v1/flow/form/columns").param("table", "sys_user").header(HttpHeaders.AUTHORIZATION, memberToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/codegen/table").header(HttpHeaders.AUTHORIZATION, memberToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/audit/list").param("bizType", "workflow").param("bizId", "1").header(HttpHeaders.AUTHORIZATION, memberToken)).andExpect(status().isForbidden());
        assertNotEquals("00000", extractCode(mvc.perform(get("/api/v1/flow/form/columns")
                .param("table", "sys_user").header(HttpHeaders.AUTHORIZATION, adminToken)).andReturn()));

        boolean keepTestData = Boolean.getBoolean("keepTestData");
        Long leaveId = null;
        Long instanceId = null;
        Long runningLeaveId = null;
        Long runningInstanceId = null;
        try {
            // ========== B. 保存草稿 + 拦截他人盗用草稿 + 发起流程 ==========
            String draftBody = """
                    {
                      "leaveType": "annual",
                      "startDate": "2026-11-21",
                      "endDate": "2026-11-21",
                      "days": 1,
                      "reason": "【实测已归档】请假全流程5节点审批通过验证"
                    }
                    """;
            JsonNode draftJson = readJson(mvc.perform(post("/api/v1/leave/draft")
                    .contentType(MediaType.APPLICATION_JSON).content(draftBody)
                    .header(HttpHeaders.AUTHORIZATION, managerToken))
                    .andExpect(status().isOk()).andReturn());
            assertEquals("00000", draftJson.path("code").asText());
            leaveId = draftJson.path("data").path("id").asLong();

            // 无关用户盗用草稿发起 → 拒绝
            assertNotEquals("00000", extractCode(mvc.perform(post("/api/v1/leave/start")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(String.format("{\"id\":%d,\"days\":1,\"reason\":\"盗用\"}", leaveId))
                    .header(HttpHeaders.AUTHORIZATION, hrToken)).andReturn()));

            // 本人发起请假流程（≤3天 → N-A-00003 部门经理审批，同时触发迁移后的 LeaveNodeListener）
            JsonNode startJson = readJson(mvc.perform(post("/api/v1/leave/start")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(String.format("""
                            {"id":%d,"leaveType":"annual","startDate":"2026-11-21","endDate":"2026-11-21","days":1,"reason":"【实测已归档】请假全流程5节点审批通过验证"}
                            """, leaveId))
                    .header(HttpHeaders.AUTHORIZATION, managerToken))
                    .andExpect(status().isOk()).andReturn());
            assertEquals("00000", startJson.path("code").asText(), "发起失败: " + startJson);
            instanceId = startJson.path("data").path("flowInstanceId").asLong();
            assertTrue(instanceId > 0);

            // ========== C. IDOR 越权拦截（无关人员 HR 无法查看/终止） ==========
            assertNotEquals("00000", extractCode(mvc.perform(get("/api/v1/leave/" + leaveId)
                    .header(HttpHeaders.AUTHORIZATION, hrToken)).andReturn()));
            assertNotEquals("00000", extractCode(mvc.perform(get("/api/v1/flow/instance/" + instanceId)
                    .header(HttpHeaders.AUTHORIZATION, hrToken)).andReturn()));
            assertNotEquals("00000", extractCode(mvc.perform(post("/api/v1/leave/terminate/" + leaveId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(String.format("{\"instanceId\":%d,\"message\":\"越权终止\"}", instanceId))
                    .header(HttpHeaders.AUTHORIZATION, hrToken)).andReturn()));

            // ========== D. 节点1：部门经理审批 (N-A-00003) — 故意伪造 handler="1" ==========
            Long task1 = findMyTodoTaskId(mvc, managerToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, managerToken, instanceId, leaveId);
            approveLeave(mvc, managerToken, leaveId, instanceId, task1, "1", "部门经理同意");

            // 验证伪造 handler="1" 被强制覆写为真实办理人 "4"
            List<HisTask> hisAfter1 = FlowEngine.hisTaskService().getByInsId(instanceId);
            assertTrue(hisAfter1.stream().anyMatch(h -> "4".equals(h.getApprover())));
            assertFalse(hisAfter1.stream().anyMatch(h -> "1".equals(h.getApprover())));

            // ========== E. 抄送人(admin) 在「抄送给我的」能看到并正常加载详情（N-A-00007 配置了 users1=user:2） ==========
            JsonNode ccJson = readJson(mvc.perform(get("/api/v1/flow/cc/me")
                    .header(HttpHeaders.AUTHORIZATION, adminToken))
                    .andExpect(status().isOk()).andReturn());
            assertEquals("00000", ccJson.path("code").asText());
            final Long insIdRef = instanceId;
            boolean ccFound = false;
            for (JsonNode item : ccJson.path("data")) {
                if (String.valueOf(insIdRef).equals(item.path("instanceId").asText())) {
                    ccFound = true;
                    break;
                }
            }
            assertTrue(ccFound, "抄送人 admin 应在抄送列表中看到该实例");
            verifyDetailPageApisWork(mvc, adminToken, instanceId, leaveId);

            // ========== F. 并行分支 节点2a：财务审批 (N-A-00006, dept:3) ==========
            Long taskFinance = findMyTodoTaskId(mvc, financeToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, financeToken, instanceId, leaveId);
            approveLeave(mvc, financeToken, leaveId, instanceId, taskFinance, "8", "财务审批同意");

            // ========== G. 并行分支 节点2b：直属领导审批 (N-A-00007, role:5) ==========
            Long taskDirect = findMyTodoTaskId(mvc, memberToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, memberToken, instanceId, leaveId);
            approveLeave(mvc, memberToken, leaveId, instanceId, taskDirect, "5", "直属领导同意");

            // ========== H. 包容网关分支 节点3a：行政确认 (N-A-00010, dept:4) ==========
            Long taskXz = findMyTodoTaskId(mvc, xzToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, xzToken, instanceId, leaveId);
            approveLeave(mvc, xzToken, leaveId, instanceId, taskXz, "9", "行政确认通过");

            // ========== I. 包容网关分支 节点3b：总经理审批 (N-A-00011, dept:5) ==========
            Long taskGm = findMyTodoTaskId(mvc, gmToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, gmToken, instanceId, leaveId);
            approveLeave(mvc, gmToken, leaveId, instanceId, taskGm, "10", "总经理最终同意");

            // ========== J. 终态校验：流程已结束 (flowStatus=8)，请假单状态已同步为 2(已通过) ==========
            Instance finishedInst = FlowEngine.insService().getById(instanceId);
            assertNotNull(finishedInst);
            assertEquals("8", finishedInst.getFlowStatus(), "走完全部节点后流程实例应处于 8(已完成)");

            LeaveRequest finishedLeave = leaveRequestMapper.selectById(leaveId);
            assertNotNull(finishedLeave);
            assertEquals(2, finishedLeave.getStatus(), "走完全部节点后请假单状态应同步为 2(已通过)");
            assertEquals("总经理最终同意", finishedLeave.getResultMessage(), "终态审批意见应正确回写");

            // 已办与详情在结束后仍可正常访问（同时验证 admin / 流程管理员也可完整查看归档详情）
            verifyDetailPageApisWork(mvc, managerToken, instanceId, leaveId);
            verifyDetailPageApisWork(mvc, adminToken, instanceId, leaveId);
            JsonNode doneJson = readJson(mvc.perform(get("/api/v1/flow/done")
                    .header(HttpHeaders.AUTHORIZATION, gmToken))
                    .andExpect(status().isOk()).andReturn());
            assertEquals("00000", doneJson.path("code").asText());

            // ========== K. 若开启 keepTestData=true，再额外造一条停留在并行审批节点的真实请假单供前端体验 ==========
            if (keepTestData) {
                JsonNode runStartJson = readJson(mvc.perform(post("/api/v1/leave/start")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"leaveType":"personal","startDate":"2026-11-24","endDate":"2026-11-25","days":2,"reason":"【实测审批中】已通过部门经理，当前停留在财务+直属领导并行审批"}
                                """)
                        .header(HttpHeaders.AUTHORIZATION, managerToken))
                        .andExpect(status().isOk()).andReturn());
                assertEquals("00000", runStartJson.path("code").asText());
                runningLeaveId = runStartJson.path("data").path("id").asLong();
                runningInstanceId = runStartJson.path("data").path("flowInstanceId").asLong();

                Long runTask1 = findMyTodoTaskId(mvc, managerToken, runningInstanceId, "请假单 #" + runningLeaveId);
                approveLeave(mvc, managerToken, runningLeaveId, runningInstanceId, runTask1, "4", "部门经理已同意，转入财务与直属领导并行审批");
                verifyDetailPageApisWork(mvc, adminToken, runningInstanceId, runningLeaveId);
                verifyDetailPageApisWork(mvc, financeToken, runningInstanceId, runningLeaveId);
                verifyDetailPageApisWork(mvc, memberToken, runningInstanceId, runningLeaveId);

                System.out.println("=== KEPT LIVE TEST DATA ===");
                System.out.println("COMPLETED_LEAVE_ID=" + leaveId + ", COMPLETED_INSTANCE_ID=" + instanceId);
                System.out.println("RUNNING_LEAVE_ID=" + runningLeaveId + ", RUNNING_INSTANCE_ID=" + runningInstanceId);
            }
        } finally {
            // 默认自动化单测清理测试数据；传 -DkeepTestData=true 时保留真实数据供人工在前端界面验收
            if (!keepTestData) {
                if (instanceId != null) {
                    mvc.perform(post("/api/v1/flow/admin/instances/" + instanceId + "/reset")
                            .header(HttpHeaders.AUTHORIZATION, adminToken));
                }
                if (leaveId != null) {
                    leaveRequestMapper.deleteById(leaveId);
                }
                if (runningInstanceId != null) {
                    mvc.perform(post("/api/v1/flow/admin/instances/" + runningInstanceId + "/reset")
                            .header(HttpHeaders.AUTHORIZATION, adminToken));
                }
                if (runningLeaveId != null) {
                    leaveRequestMapper.deleteById(runningLeaveId);
                }
            }
        }
    }

    @Test
    @DisplayName("完整走通请假>3天分支（发起→HR审批(会签)→财务+直属领导并行→行政+总经办终审(会签)→结束归档）")
    void fullLeaveOver3DaysHrBranchTest() throws Exception {
        MockMvc mvc = mockMvc();
        boolean keepTestData = Boolean.getBoolean("keepTestData");

        String adminToken   = bearerToken(2L,  "admin",        1L, Set.of("ADMIN", "flow_admin"));
        String managerToken = bearerToken(4L,  "dept_manager", 1L, Set.of("DEPT_MANAGER"));
        String memberToken  = bearerToken(5L,  "dept_member",  1L, Set.of("DEPT_MEMBER"));
        String hrToken      = bearerToken(6L,  "employee",     2L, Set.of("EMPLOYEE"));
        String financeToken = bearerToken(8L,  "finance_user", 3L, Set.of("EMPLOYEE"));
        String xzToken      = bearerToken(9L,  "admin_user",   4L, Set.of("DEPT_MEMBER"));
        String gmToken      = bearerToken(10L, "gm_user",      5L, Set.of("DEPT_MANAGER"));

        Long leaveId = null;
        Long instanceId = null;
        try {
            // 1. dept_manager 发起 5 天请假（>3天 → 走 N-A-00004 HR审批(会签) 分支）
            JsonNode startJson = readJson(mvc.perform(post("/api/v1/leave/start")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"leaveType":"annual","startDate":"2026-12-01","endDate":"2026-12-05","days":5,"reason":"【实测>3天已归档】HR会签分支全流程走通验证"}
                            """)
                    .header(HttpHeaders.AUTHORIZATION, managerToken))
                    .andExpect(status().isOk()).andReturn());
            assertEquals("00000", startJson.path("code").asText(), "发起>3天请假失败: " + startJson);
            leaveId = startJson.path("data").path("id").asLong();
            instanceId = startJson.path("data").path("flowInstanceId").asLong();

            // 2. HR审批(会签) N-A-00004 (dept:2 → employee)
            Long taskHr = findMyTodoTaskId(mvc, hrToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, hrToken, instanceId, leaveId);
            approveLeave(mvc, hrToken, leaveId, instanceId, taskHr, "6", "HR会签审核通过");

            // 3. 并行分支1：财务审批(票签) N-A-00006 (dept:3 → finance_user)
            Long taskFinance = findMyTodoTaskId(mvc, financeToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, financeToken, instanceId, leaveId);
            approveLeave(mvc, financeToken, leaveId, instanceId, taskFinance, "8", "财务审核通过");

            // 4. 并行分支2：直属领导审批 N-A-00007 (role:5 → dept_member)
            Long taskDirect = findMyTodoTaskId(mvc, memberToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, memberToken, instanceId, leaveId);
            approveLeave(mvc, memberToken, leaveId, instanceId, taskDirect, "5", "直属领导审批通过");

            // 5. 包容分支1：行政确认 N-A-00010 (dept:4 → admin_user)
            Long taskXz = findMyTodoTaskId(mvc, xzToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, xzToken, instanceId, leaveId);
            approveLeave(mvc, xzToken, leaveId, instanceId, taskXz, "9", "行政确认通过");

            // 6. 包容分支2：总经办终审(会签) N-A-00011 (dept:5 → gm_user)
            Long taskGm = findMyTodoTaskId(mvc, gmToken, instanceId, "请假单 #" + leaveId);
            verifyDetailPageApisWork(mvc, gmToken, instanceId, leaveId);
            approveLeave(mvc, gmToken, leaveId, instanceId, taskGm, "10", "总经办终审会签通过");

            // 7. 终态校验
            Instance finishedInst = FlowEngine.insService().getById(instanceId);
            assertNotNull(finishedInst);
            assertEquals("8", finishedInst.getFlowStatus(), ">3天分支走完后实例状态应为 8(已完成)");
            LeaveRequest finishedLeave = leaveRequestMapper.selectById(leaveId);
            assertNotNull(finishedLeave);
            assertEquals(2, finishedLeave.getStatus(), ">3天请假单走完后状态应为 2(已通过)");
            assertEquals("总经办终审会签通过", finishedLeave.getResultMessage());

            verifyDetailPageApisWork(mvc, adminToken, instanceId, leaveId);
            System.out.println("=== KEPT OVER-3-DAYS HR BRANCH DATA ===");
            System.out.println("HR_COMPLETED_LEAVE_ID=" + leaveId + ", HR_COMPLETED_INSTANCE_ID=" + instanceId);
        } finally {
            if (!keepTestData) {
                if (instanceId != null) {
                    mvc.perform(post("/api/v1/flow/admin/instances/" + instanceId + "/reset")
                            .header(HttpHeaders.AUTHORIZATION, adminToken));
                }
                if (leaveId != null) {
                    leaveRequestMapper.deleteById(leaveId);
                }
            }
        }
    }

    /** 完整校验前端详情页依赖的所有接口 */
    private void verifyDetailPageApisWork(MockMvc mvc, String token, Long instanceId, Long leaveId) throws Exception {
        JsonNode instRes = readJson(mvc.perform(get("/api/v1/flow/instance/" + instanceId)
                .header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk()).andReturn());
        assertEquals("00000", instRes.path("code").asText(), "instanceDetail 失败: " + instRes);
        assertEquals("F-202608-00001", instRes.path("data").path("flowCode").asText());

        JsonNode traceRes = readJson(mvc.perform(get("/api/v1/flow/instance/" + instanceId + "/trace")
                .header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk()).andReturn());
        assertEquals("00000", traceRes.path("code").asText(), "instanceTrace 失败: " + traceRes);

        JsonNode leaveByInst = readJson(mvc.perform(get("/api/v1/leave/instance/" + instanceId)
                .header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk()).andReturn());
        assertEquals("00000", leaveByInst.path("code").asText(), "getLeaveByInstanceId 失败: " + leaveByInst);
        assertEquals(leaveId, leaveByInst.path("data").path("id").asLong());

        JsonNode chartRes = readJson(mvc.perform(get("/warm-flow/query-flow-chart/" + instanceId)
                .header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk()).andReturn());
        assertEquals(200, chartRes.path("code").asInt(), "queryFlowChart 失败: " + chartRes);
    }

    private Long findMyTodoTaskId(MockMvc mvc, String token, Long instanceId, String expectedLabel) throws Exception {
        JsonNode todoJson = readJson(mvc.perform(get("/api/v1/flow/todo")
                .header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk()).andReturn());
        assertEquals("00000", todoJson.path("code").asText());
        for (JsonNode item : todoJson.path("data")) {
            if (String.valueOf(instanceId).equals(item.path("instanceId").asText())) {
                assertEquals(expectedLabel, item.path("businessLabel").asText());
                return Long.valueOf(item.path("id").asText());
            }
        }
        fail("待办列表中未找到实例 " + instanceId + " 的待办任务");
        return null;
    }

    private void approveLeave(MockMvc mvc, String token, Long leaveId, Long instanceId,
                              Long taskId, String handler, String message) throws Exception {
        String body = String.format("""
                {"taskId":%d,"instanceId":%d,"handler":"%s","skipType":"PASS","message":"%s"}
                """, taskId, instanceId, handler, message);
        JsonNode res = readJson(mvc.perform(post("/api/v1/leave/approve/" + leaveId)
                .contentType(MediaType.APPLICATION_JSON).content(body)
                .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk()).andReturn());
        assertEquals("00000", res.path("code").asText(), "审批失败(" + message + "): " + res);
    }

    private JsonNode readJson(MvcResult res) throws Exception {
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String extractCode(MvcResult res) throws Exception {
        String body = res.getResponse().getContentAsString();
        if (body == null || body.isBlank()) {
            return String.valueOf(res.getResponse().getStatus());
        }
        return objectMapper.readTree(body).path("code").asText();
    }
}
