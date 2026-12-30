package com.sk.boot.flowengine;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.sk.boot.flowengine.designer.dto.HandlerQuery;
import com.sk.boot.flowengine.designer.service.SysHandlerSelectServiceImpl;
import com.sk.boot.flowengine.designer.service.impl.ChartExtServiceImpl;
import com.sk.boot.flowengine.designer.vo.HandlerFeedBackVo;
import com.sk.boot.flowengine.designer.vo.HandlerSelectVo;
import com.sk.boot.flowengine.handler.DynamicHandlerResolver;
import com.sk.boot.flowengine.handler.DynamicHandlerStrategy;
import com.sk.boot.flowengine.handler.FlowPermissionHandler;
import com.sk.boot.system.model.entity.Dept;
import com.sk.boot.system.model.entity.Role;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.model.entity.UserRole;
import com.sk.boot.system.service.DeptService;
import com.sk.boot.system.service.RoleService;
import com.sk.boot.system.service.UserRoleService;
import com.sk.boot.system.service.UserService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.warm.flow.core.dto.DefJson;
import org.dromara.warm.flow.core.dto.NodeJson;
import org.dromara.warm.flow.core.entity.Instance;
import org.dromara.warm.flow.orm.entity.FlowInstance;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 动态办理人（发起人本部门领导/多部门隔离/向上查找）、部门角色组合、多角色与全角色发起权限单元测试
 */
class FlowDynamicHandlerTest {

    private UserService userService;
    private UserRoleService userRoleService;
    private DeptService deptService;
    private RoleService roleService;
    private DynamicHandlerResolver resolver;

    @BeforeAll
    static void initLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> cls : List.of(SysUser.class, UserRole.class, Dept.class, Role.class)) {
            if (TableInfoHelper.getTableInfo(cls) == null) {
                TableInfoHelper.initTableInfo(assistant, cls);
            }
        }
    }

    @BeforeEach
    void setUp() {
        userService = mock(UserService.class);
        userRoleService = mock(UserRoleService.class);
        deptService = mock(DeptService.class);
        roleService = mock(RoleService.class);
        resolver = new DynamicHandlerResolver(userService, userRoleService, deptService, roleService);
    }

    @Test
    void starterDeptLeaderShouldClimbParentAndIsolateOtherDepts() {
        // 组织架构：1=研发部(parent=0) -> 2=需求一部(parent=1), 3=Qa质量管理(parent=1)；5=总经办(parent=0)；6=财务部(parent=0)
        Dept rd = dept(1L, 0L, "研发部");
        Dept req1 = dept(2L, 1L, "需求一部");
        Dept gmDept = dept(5L, 0L, "总经办");
        Dept fin = dept(6L, 0L, "财务部");
        when(deptService.getById(1L)).thenReturn(rd);
        when(deptService.getById(2L)).thenReturn(req1);
        when(deptService.getById(5L)).thenReturn(gmDept);
        when(deptService.getById(6L)).thenReturn(fin);

        Role mgrRole = role(4L, "DEPT_MANAGER", "部门主管");
        when(roleService.getOne(any(Wrapper.class))).thenReturn(mgrRole);

        // 两位部门主管分别在 研发部(user:4) 和 总经办(user:10)
        UserRole urRdMgr = new UserRole();
        urRdMgr.setUserId(4L);
        urRdMgr.setRoleId(4L);
        UserRole urGm = new UserRole();
        urGm.setUserId(10L);
        urGm.setRoleId(4L);
        when(userRoleService.list(any(Wrapper.class))).thenReturn(List.of(urRdMgr, urGm));

        SysUser lisi = user(5L, "dept_member", "研发-需求-李四", 2L, 1);
        SysUser zhangsan = user(4L, "dept_manager", "研发组长-张三", 1L, 1);
        SysUser finUser = user(8L, "finance_user", "财务-高兴兴", 6L, 1);

        // 第一次查 dept=2（需求一部，只有李四，无主管），第二次查 dept=1（研发部，命中张三）
        when(userService.list(any(Wrapper.class)))
                .thenReturn(List.of(lisi))
                .thenReturn(List.of(zhangsan));

        List<String> handlers = resolver.resolveExpression(
                DynamicHandlerResolver.DYN_STARTER_DEPT_LEADER,
                Map.of(DynamicHandlerResolver.VAR_STARTER_ID, 5L, DynamicHandlerResolver.VAR_STARTER_DEPT_ID, 2L)
        );
        // 精准命中研发组长-张三，绝不串给总经办的 user:10
        assertEquals(List.of("user:4"), handlers);

        // 无总经办时：财务部无部门主管且无上级部门 -> 返回空（绝不串给兄弟部门研发组长 user:4）
        when(deptService.listAllActiveDeptsUnfiltered()).thenReturn(List.of(rd, req1, fin));
        when(userService.list(any(Wrapper.class))).thenReturn(List.of(finUser));
        List<String> finNoGmHandlers = resolver.resolveExpression(
                DynamicHandlerResolver.DYN_STARTER_DEPT_LEADER,
                Map.of(DynamicHandlerResolver.VAR_STARTER_ID, 8L, DynamicHandlerResolver.VAR_STARTER_DEPT_ID, 6L)
        );
        assertTrue(finNoGmHandlers.isEmpty());

        // 存在总经办(code=zjb)时：扁平直管部门(财务部)或部门主管本人(研发组长-张三)请假 -> 自动汇报给总经理-陈大山(user:10)
        gmDept.setCode("zjb");
        SysUser gmUser = user(10L, "gm_user", "总经理-陈大山", 5L, 1);
        when(deptService.listAllActiveDeptsUnfiltered()).thenReturn(List.of(rd, req1, gmDept, fin));
        when(userService.list(any(Wrapper.class)))
                .thenReturn(List.of(zhangsan))
                .thenReturn(List.of(gmUser));
        List<String> mgrLeaveHandlers = resolver.resolveExpression(
                DynamicHandlerResolver.DYN_STARTER_DEPT_LEADER,
                Map.of(DynamicHandlerResolver.VAR_STARTER_ID, 4L, DynamicHandlerResolver.VAR_STARTER_DEPT_ID, 1L)
        );
        assertEquals(List.of("user:10"), mgrLeaveHandlers);

        // 总经理本人(user:10)发起请假：上方无更高主管 -> 兜底由本人处理避免最高负责人死锁
        when(userService.list(any(Wrapper.class)))
                .thenReturn(List.of(gmUser))
                .thenReturn(List.of(gmUser));
        List<String> gmSelfHandlers = resolver.resolveExpression(
                DynamicHandlerResolver.DYN_STARTER_DEPT_LEADER,
                Map.of(DynamicHandlerResolver.VAR_STARTER_ID, 10L, DynamicHandlerResolver.VAR_STARTER_DEPT_ID, 5L)
        );
        assertEquals(List.of("user:10"), gmSelfHandlers);

        // DynamicHandlerStrategy 包装一致（同时兼容逗号混写）
        DynamicHandlerStrategy strategy = new DynamicHandlerStrategy(resolver);
        assertEquals("dyn:", strategy.getType());
        assertEquals(List.of("user:5", "role:4"), strategy.eval("dyn:STARTER,role:4",
                Map.of(DynamicHandlerResolver.VAR_STARTER_ID, 5L)));
    }

    @Test
    void deptRoleAndSplitFlagsAndStartPermissionsShouldBeFlexible() {
        // 1. 拆分 @@ 与 , 多选组合
        List<String> split = resolver.splitPermissionFlags("role:4@@role:5,dept:6@@dept_role:1:4");
        assertEquals(List.of("role:4", "role:5", "dept:6", "dept_role:1:4"), split);

        // 2. 发起权限：留空或 all:ALL 允许全部角色
        assertTrue(resolver.matchesStartPermission(List.of(), List.of("user:6", "role:6"), 3L));
        assertTrue(resolver.matchesStartPermission(List.of("all:ALL"), List.of("user:6", "role:6"), 3L));

        // 3. 发起权限：多角色匹配
        List<String> multiRoleStart = resolver.splitPermissionFlags("role:5@@role:6");
        assertTrue(resolver.matchesStartPermission(multiRoleStart, List.of("user:6", "role:6", "dept:3"), 3L));
        assertFalse(resolver.matchesStartPermission(multiRoleStart, List.of("user:4", "role:4", "dept:1"), 1L));

        // 4. 发起权限：精细化部门+角色组合
        assertTrue(resolver.matchesStartPermission(List.of("dept_role:1:4"), List.of("user:4", "role:4", "dept:1"), 1L));
        assertFalse(resolver.matchesStartPermission(List.of("dept_role:1:4"), List.of("user:10", "role:4", "dept:5"), 5L));

        // 5. dept_role 解析仅命中指定部门+角色交集，且 FlowPermissionHandler 不会泄露未命中 dyn: 或 all:ALL
        UserRole urRdMgr = new UserRole();
        urRdMgr.setUserId(4L);
        urRdMgr.setRoleId(4L);
        UserRole urGm = new UserRole();
        urGm.setUserId(10L);
        urGm.setRoleId(4L);
        when(userRoleService.list(any(Wrapper.class))).thenReturn(List.of(urRdMgr, urGm));
        when(userService.list(any(Wrapper.class))).thenReturn(List.of(user(4L, "dept_manager", "研发组长-张三", 1L, 1)));

        FlowPermissionHandler permHandler = new FlowPermissionHandler(userService, userRoleService, resolver);
        List<String> converted = permHandler.convertPermissions(
                List.of("dept_role:1:4,user:9", "all:ALL", "dyn:STARTER_DEPT_LEADER"));
        assertEquals(List.of("user:4", "user:9"), converted);
    }

    @Test
    void enrichInstanceVariablesAndChartTooltipShouldHandleEdgeCases() {
        SysUser zhangsan = user(4L, "dept_manager", "研发组长-张三", 1L, 1);
        when(userService.getById(4L)).thenReturn(zhangsan);

        Instance legacyInst = new FlowInstance();
        legacyInst.setCreateBy("4");
        legacyInst.setVariable("{\"days\":42.0}");

        Map<String, Object> enriched = resolver.enrichInstanceVariables(legacyInst, Map.of("extra", "ok"));
        assertEquals(4L, enriched.get(DynamicHandlerResolver.VAR_STARTER_ID));
        assertEquals(1L, enriched.get(DynamicHandlerResolver.VAR_STARTER_DEPT_ID));
        assertEquals("ok", enriched.get("extra"));

        // ChartExtServiceImpl：开始节点无 ext 属性也必须正常展示「发起权限」，审批节点抄送人转为中文名
        when(userService.listByIds(any())).thenReturn(List.of(zhangsan));
        SysHandlerSelectServiceImpl selectService = new SysHandlerSelectServiceImpl(
                roleService, deptService, userService, resolver);
        ChartExtServiceImpl chartExt = new ChartExtServiceImpl(resolver, selectService);

        NodeJson startNode = new NodeJson();
        startNode.setNodeType(0);
        startNode.setNodeCode("N-S-00001");
        startNode.setPermissionFlag("all:ALL");

        NodeJson approveNode = new NodeJson();
        approveNode.setNodeType(1);
        approveNode.setNodeCode("N-A-00003");
        approveNode.setPermissionFlag("dyn:STARTER_DEPT_LEADER");
        approveNode.setExtMap(Map.of("users1", "user:4"));

        DefJson defJson = new DefJson();
        defJson.setNodeList(List.of(startNode, approveNode));
        chartExt.execute(defJson);

        assertNotNull(startNode.getPromptContent());
        assertEquals("发起权限: ", startNode.getPromptContent().getInfo().get(0).getPrefix());
        assertEquals("全部人员（允许所有角色）", startNode.getPromptContent().getInfo().get(0).getContent());

        assertNotNull(approveNode.getPromptContent());
        assertTrue(approveNode.getPromptContent().getInfo().stream()
                .anyMatch(i -> "抄送人: ".equals(i.getPrefix()) && "研发组长-张三".equals(i.getContent())));
    }

    @Test
    void handlerSelectServiceShouldExposeDynamicAndDeptRoleTabsAndFeedback() {
        Dept rd = dept(1L, 0L, "研发部");
        Role mgr = role(4L, "DEPT_MANAGER", "部门主管");
        when(roleService.list(any(Wrapper.class))).thenReturn(List.of(mgr));
        when(deptService.listAllActiveDeptsUnfiltered()).thenReturn(List.of(rd));
        when(deptService.getById(1L)).thenReturn(rd);
        when(roleService.getById(4L)).thenReturn(mgr);

        SysHandlerSelectServiceImpl selectService = new SysHandlerSelectServiceImpl(
                roleService, deptService, userService, resolver);

        assertEquals(List.of("用户", "角色", "部门", "动态规则", "部门角色"), selectService.getHandlerType());

        HandlerQuery dynQuery = new HandlerQuery();
        dynQuery.setHandlerType("动态规则");
        HandlerSelectVo dynVo = selectService.getHandlerSelect(dynQuery);
        assertTrue(dynVo.getHandlerAuths().getRows().stream()
                .anyMatch(a -> DynamicHandlerResolver.DYN_STARTER_DEPT_LEADER.equals(a.getStorageId())));
        assertTrue(dynVo.getHandlerAuths().getRows().stream()
                .anyMatch(a -> DynamicHandlerResolver.ALL_FLAG.equals(a.getStorageId())));
        assertTrue(dynVo.getHandlerAuths().getRows().stream()
                .anyMatch(a -> "dyn:STARTER_DEPT_ROLE:4".equals(a.getStorageId())));

        HandlerQuery drQuery = new HandlerQuery();
        drQuery.setHandlerType("部门角色");
        HandlerSelectVo drVo = selectService.getHandlerSelect(drQuery);
        assertTrue(drVo.getHandlerAuths().getRows().stream()
                .anyMatch(a -> "dept_role:1:4".equals(a.getStorageId())));

        List<HandlerFeedBackVo> feedback = selectService.handlerFeedback(
                List.of("all:ALL", "dyn:STARTER_DEPT_LEADER", "dept_role:1:4", "dyn:STARTER_DEPT_ROLE:4"));
        assertEquals("全部人员（允许所有角色）", feedback.get(0).getHandlerName());
        assertEquals("发起人本部门领导（无则向上级部门查找）", feedback.get(1).getHandlerName());
        assertEquals("研发部 / 部门主管", feedback.get(2).getHandlerName());
        assertEquals("发起人本部门-部门主管（无则向上查找）", feedback.get(3).getHandlerName());
    }

    private Dept dept(Long id, Long parentId, String name) {
        Dept d = new Dept();
        d.setId(id);
        d.setParentId(parentId);
        d.setName(name);
        d.setStatus(1);
        return d;
    }

    private Role role(Long id, String code, String name) {
        Role r = new Role();
        r.setId(id);
        r.setCode(code);
        r.setName(name);
        r.setStatus(1);
        return r;
    }

    private SysUser user(Long id, String username, String nickname, Long deptId, Integer status) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setUsername(username);
        u.setNickname(nickname);
        u.setDeptId(deptId);
        u.setStatus(status);
        return u;
    }
}
