package com.sk.boot.flowengine.handler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.system.model.entity.Dept;
import com.sk.boot.system.model.entity.Role;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.model.entity.UserRole;
import com.sk.boot.system.service.DeptService;
import com.sk.boot.system.service.RoleService;
import com.sk.boot.system.service.UserRoleService;
import com.sk.boot.system.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.entity.Instance;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 流程引擎动态办理人与灵活人员规则解析器
 *
 * <p>统一支持以下存储标识格式（可任意用 {@code @@} 或 {@code ,} 多选组合）：
 * <ul>
 *   <li>{@code all:ALL} — 全部人员（用于开始节点发起权限，表示允许所有角色/用户发起）</li>
 *   <li>{@code dyn:STARTER} — 流程发起人本人</li>
 *   <li>{@code dyn:STARTER_DEPT_LEADER} — 发起人本部门领导（沿组织树向上查找 {@code DEPT_MANAGER}，多部门严格隔离）</li>
 *   <li>{@code dyn:STARTER_PARENT_DEPT_LEADER} — 发起人上级部门领导（跳过本部门，从父部门逐级向上查找）</li>
 *   <li>{@code dyn:STARTER_DEPT_MEMBERS} — 发起人本部门全部启用成员</li>
 *   <li>{@code dyn:STARTER_DEPT_ROLE:{roleId}} — 发起人本部门指定角色（本部门无则沿组织树向上查找）</li>
 *   <li>{@code dept_role:{deptId}:{roleId}} — 指定部门下的指定角色（精确到部门+角色交集）</li>
 *   <li>{@code user:{id}} / {@code role:{id}} / {@code dept:{id}} — 常规静态用户/角色/部门</li>
 * </ul>
 *
 * @author sk
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DynamicHandlerResolver {

    public static final String VAR_STARTER_ID = "_starterId";
    public static final String VAR_STARTER_DEPT_ID = "_starterDeptId";

    public static final String ALL_FLAG = "all:ALL";
    public static final String PREFIX_DYN = "dyn:";
    public static final String PREFIX_DEPT_ROLE = "dept_role:";
    public static final String DYN_STARTER = "dyn:STARTER";
    public static final String DYN_STARTER_DEPT_LEADER = "dyn:STARTER_DEPT_LEADER";
    public static final String DYN_STARTER_PARENT_DEPT_LEADER = "dyn:STARTER_PARENT_DEPT_LEADER";
    public static final String DYN_STARTER_DEPT_MEMBERS = "dyn:STARTER_DEPT_MEMBERS";
    public static final String PREFIX_STARTER_DEPT_ROLE = "dyn:STARTER_DEPT_ROLE:";

    public static final String DEPT_MANAGER_ROLE_CODE = "DEPT_MANAGER";

    private final UserService userService;
    private final UserRoleService userRoleService;
    private final DeptService deptService;
    private final RoleService roleService;

    /**
     * 安全拆分 permissionFlag（同时兼容 Warm-Flow 的 {@code @@} 与历史 {@code ,} 分隔符）
     */
    public List<String> splitPermissionFlags(String permissionFlag) {
        if (!StringUtils.hasText(permissionFlag)) {
            return Collections.emptyList();
        }
        List<String> result = new ArrayList<>();
        for (String part : permissionFlag.split("@@")) {
            if (!StringUtils.hasText(part)) {
                continue;
            }
            for (String sub : part.split(",")) {
                String trimmed = sub.trim();
                if (!trimmed.isEmpty()) {
                    result.add(trimmed);
                }
            }
        }
        return result.stream().distinct().collect(Collectors.toList());
    }

    /**
     * 判断发起权限集合是否代表「允许全部角色/全部人员发起」
     */
    public boolean isAllowAll(Collection<String> flags) {
        if (flags == null || flags.isEmpty()) {
            return true;
        }
        return flags.stream().anyMatch(f -> ALL_FLAG.equalsIgnoreCase(f) || "ALL".equalsIgnoreCase(f));
    }

    /**
     * 判断单个标识是否为动态/组合规则
     */
    public boolean isDynamicOrComposite(String perm) {
        if (!StringUtils.hasText(perm)) {
            return false;
        }
        return perm.startsWith(PREFIX_DYN) || perm.startsWith(PREFIX_DEPT_ROLE);
    }

    /**
     * 解析单个动态或组合办理人规则，返回 {@code user:{id}} 列表
     *
     * @param expression 权限标识（如 {@code dyn:STARTER_DEPT_LEADER}、{@code dept_role:1:4}）
     * @param variables  流程变量（应含 {@code _starterId}/{@code _starterDeptId}，缺失时回退当前登录用户）
     * @return 解析出的实际用户标识列表 {@code ["user:4", ...]}
     */
    public List<String> resolveExpression(String expression, Map<String, Object> variables) {
        if (!StringUtils.hasText(expression)) {
            return Collections.emptyList();
        }
        String expr = expression.trim();

        // 1. 指定部门 + 指定角色：dept_role:{deptId}:{roleId}
        if (expr.startsWith(PREFIX_DEPT_ROLE)) {
            return resolveDeptRole(expr.substring(PREFIX_DEPT_ROLE.length()));
        }

        if (!expr.startsWith(PREFIX_DYN)) {
            return Collections.emptyList();
        }

        Long starterId = extractStarterId(variables);
        Long starterDeptId = extractStarterDeptId(variables, starterId);

        // 2. 发起人本人
        if (DYN_STARTER.equals(expr)) {
            return starterId != null ? List.of("user:" + starterId) : Collections.emptyList();
        }

        // 3. 发起人本部门领导（无则沿组织树向上查找 DEPT_MANAGER，顶层无主管时汇报至总经办）
        if (DYN_STARTER_DEPT_LEADER.equals(expr)) {
            Long managerRoleId = findDeptManagerRoleId();
            if (managerRoleId == null) {
                log.warn("[DynamicHandlerResolver] 系统未找到编码为 {} 的部门主管角色", DEPT_MANAGER_ROLE_CODE);
                return Collections.emptyList();
            }
            return resolveDeptHierarchyByRole(starterDeptId, managerRoleId, starterId, false, true);
        }

        // 4. 发起人上级部门领导（跳过本部门，从父部门开始逐级向上查找 DEPT_MANAGER，顶层汇报至总经办）
        if (DYN_STARTER_PARENT_DEPT_LEADER.equals(expr)) {
            Long managerRoleId = findDeptManagerRoleId();
            if (managerRoleId == null) {
                return Collections.emptyList();
            }
            return resolveDeptHierarchyByRole(starterDeptId, managerRoleId, starterId, true, true);
        }

        // 5. 发起人本部门全员
        if (DYN_STARTER_DEPT_MEMBERS.equals(expr)) {
            if (starterDeptId == null) {
                return Collections.emptyList();
            }
            return userService.list(new LambdaQueryWrapper<SysUser>()
                            .eq(SysUser::getDeptId, starterDeptId)
                            .eq(SysUser::getStatus, 1))
                    .stream()
                    .map(u -> "user:" + u.getId())
                    .distinct()
                    .collect(Collectors.toList());
        }

        // 6. 发起人本部门指定角色（无则沿组织树向上查找）：dyn:STARTER_DEPT_ROLE:{roleId}
        if (expr.startsWith(PREFIX_STARTER_DEPT_ROLE)) {
            String roleIdStr = expr.substring(PREFIX_STARTER_DEPT_ROLE.length()).trim();
            if (!roleIdStr.matches("\\d+")) {
                return Collections.emptyList();
            }
            Long roleId = Long.parseLong(roleIdStr);
            return resolveDeptHierarchyByRole(starterDeptId, roleId, starterId, false, false);
        }

        log.warn("[DynamicHandlerResolver] 未知动态办理人规则: {}", expr);
        return Collections.emptyList();
    }

    /**
     * 解析当前登录用户是否满足某条发起权限规则（支持 user: / role: / dept: / dept_role: / all:ALL）
     */
    public boolean matchesStartPermission(Collection<String> startFlags, List<String> userPerms, Long userDeptId) {
        if (isAllowAll(startFlags)) {
            return true;
        }
        Set<String> userPermSet = userPerms == null ? Collections.emptySet() : new HashSet<>(userPerms);
        for (String flag : startFlags) {
            if (!StringUtils.hasText(flag)) {
                continue;
            }
            String trimmed = flag.trim();
            if (userPermSet.contains(trimmed)) {
                return true;
            }
            // 支持 dept_role:{deptId}:{roleId} 作为精细化发起权限
            if (trimmed.startsWith(PREFIX_DEPT_ROLE) && userDeptId != null) {
                String[] parts = trimmed.substring(PREFIX_DEPT_ROLE.length()).split(":");
                if (parts.length == 2 && parts[0].matches("\\d+") && parts[1].matches("\\d+")) {
                    long requiredDeptId = Long.parseLong(parts[0]);
                    String requiredRolePerm = "role:" + parts[1];
                    if (userDeptId == requiredDeptId && userPermSet.contains(requiredRolePerm)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 将任意存储标识（含动态规则与组合规则）格式化为可读中文名称
     */
    public String resolveLabel(String storageId) {
        if (!StringUtils.hasText(storageId)) {
            return "";
        }
        String id = storageId.trim();
        if (ALL_FLAG.equalsIgnoreCase(id)) {
            return "全部人员（允许所有角色）";
        }
        if (DYN_STARTER.equals(id)) {
            return "流程发起人本人";
        }
        if (DYN_STARTER_DEPT_LEADER.equals(id)) {
            return "发起人本部门领导（无则向上级部门查找）";
        }
        if (DYN_STARTER_PARENT_DEPT_LEADER.equals(id)) {
            return "发起人上级部门领导";
        }
        if (DYN_STARTER_DEPT_MEMBERS.equals(id)) {
            return "发起人本部门全员";
        }
        if (id.startsWith(PREFIX_STARTER_DEPT_ROLE)) {
            String roleIdStr = id.substring(PREFIX_STARTER_DEPT_ROLE.length()).trim();
            if (roleIdStr.matches("\\d+")) {
                Role role = roleService.getById(Long.parseLong(roleIdStr));
                if (role != null) {
                    return "发起人本部门-" + role.getName() + "（无则向上查找）";
                }
            }
            return id;
        }
        if (id.startsWith(PREFIX_DEPT_ROLE)) {
            String[] parts = id.substring(PREFIX_DEPT_ROLE.length()).split(":");
            if (parts.length == 2 && parts[0].matches("\\d+") && parts[1].matches("\\d+")) {
                Dept dept = deptService.getById(Long.parseLong(parts[0]));
                Role role = roleService.getById(Long.parseLong(parts[1]));
                String deptName = dept != null ? dept.getName() : ("部门#" + parts[0]);
                String roleName = role != null ? role.getName() : ("角色#" + parts[1]);
                return deptName + " / " + roleName;
            }
            return id;
        }
        return null;
    }

    /**
     * 从流程实例补齐发起人上下文变量（兼容未写入 {@code _starterId} 的历史在途实例、定时自动审批与驳回重走）
     */
    public Map<String, Object> enrichInstanceVariables(Instance instance, Map<String, Object> extraVars) {
        Map<String, Object> vars = new LinkedHashMap<>();
        if (instance != null) {
            try {
                Map<String, Object> instVars = instance.getVariableMap();
                if (instVars != null) {
                    vars.putAll(instVars);
                }
            } catch (Exception e) {
                if (StringUtils.hasText(instance.getVariable())
                        && cn.hutool.json.JSONUtil.isTypeJSONObject(instance.getVariable())) {
                    vars.putAll(cn.hutool.json.JSONUtil.parseObj(instance.getVariable()));
                }
            }
        }
        if (extraVars != null) {
            vars.putAll(extraVars);
        }
        Long starterId = parseLong(vars.get(VAR_STARTER_ID));
        if (starterId == null && instance != null && StringUtils.hasText(instance.getCreateBy())) {
            String creator = instance.getCreateBy().trim();
            starterId = parseLong(creator);
            if (starterId == null) {
                SysUser byUsername = userService.getOne(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getUsername, creator)
                        .last("LIMIT 1"));
                if (byUsername != null) {
                    starterId = byUsername.getId();
                    if (!vars.containsKey(VAR_STARTER_DEPT_ID) && byUsername.getDeptId() != null) {
                        vars.put(VAR_STARTER_DEPT_ID, byUsername.getDeptId());
                    }
                }
            }
            if (starterId != null) {
                vars.put(VAR_STARTER_ID, starterId);
            }
        }
        if (starterId != null && !vars.containsKey(VAR_STARTER_DEPT_ID)) {
            SysUser starter = userService.getById(starterId);
            if (starter != null && starter.getDeptId() != null) {
                vars.put(VAR_STARTER_DEPT_ID, starter.getDeptId());
            }
        }
        return vars;
    }

    /**
     * 沿组织部门树向上查找具备指定角色的启用用户
     *
     * <p>多部门严格隔离：优先在发起人本部门及直系祖先部门链中查找，绝不串给普通兄弟业务部门。
     * 当查找部门主管且直系部门链已到顶仍无上级主管（如部门经理本人请假、或未单设主管的扁平直管部门）时，
     * 自动向上汇报至「总经办」（{@code code=zjb} 或 {@code name=总经办}）；若发起人本人即为最高层级主管，则兜底返回本人避免死锁。
     */
    private List<String> resolveDeptHierarchyByRole(Long startDeptId, Long roleId, Long starterId,
                                                    boolean skipStartDept, boolean fallbackToGmOffice) {
        if (roleId == null) {
            return Collections.emptyList();
        }
        Set<Long> roleUserIds = findUserIdsByRoleId(roleId);
        if (roleUserIds.isEmpty()) {
            return Collections.emptyList();
        }

        boolean starterSelfHasRole = false;
        if (startDeptId != null) {
            Long currentDeptId = startDeptId;
            if (skipStartDept) {
                Dept startDept = deptService.getById(startDeptId);
                currentDeptId = (startDept != null && startDept.getParentId() != null && startDept.getParentId() > 0)
                        ? startDept.getParentId()
                        : null;
            }

            Set<Long> visited = new HashSet<>();
            while (currentDeptId != null && currentDeptId > 0 && visited.add(currentDeptId)) {
                List<SysUser> deptUsers = userService.list(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getDeptId, currentDeptId)
                        .eq(SysUser::getStatus, 1));
                if (starterId != null && deptUsers.stream().anyMatch(u -> starterId.equals(u.getId()) && roleUserIds.contains(u.getId()))) {
                    starterSelfHasRole = true;
                }
                List<String> matchedExcludingStarter = deptUsers.stream()
                        .filter(u -> roleUserIds.contains(u.getId()))
                        .filter(u -> starterId == null || !starterId.equals(u.getId()))
                        .map(u -> "user:" + u.getId())
                        .distinct()
                        .collect(Collectors.toList());
                if (!matchedExcludingStarter.isEmpty()) {
                    log.debug("[DynamicHandlerResolver] 沿部门树命中: startDept={}, hitDept={}, roleId={}, users={}",
                            startDeptId, currentDeptId, roleId, matchedExcludingStarter);
                    return matchedExcludingStarter;
                }

                Dept dept = deptService.getById(currentDeptId);
                if (dept == null || dept.getParentId() == null || dept.getParentId() <= 0) {
                    break;
                }
                currentDeptId = dept.getParentId();
            }
        }

        // 顶层汇报兜底：仅对部门领导规则，当直系部门链无上级主管时汇报至总经办（使用内部无数据权限裁剪查询，确保普通员工发起时也能解析总经办；绝不串给其他兄弟业务部门）
        if (fallbackToGmOffice) {
            List<Dept> allActiveDepts = deptService.listAllActiveDeptsUnfiltered();
            List<Dept> gmDepts = allActiveDepts == null ? List.of() : allActiveDepts.stream()
                    .filter(d -> d != null && ("zjb".equalsIgnoreCase(d.getCode()) || "总经办".equals(d.getName())))
                    .toList();
            if (gmDepts != null && !gmDepts.isEmpty()) {
                List<Long> gmDeptIds = gmDepts.stream().map(Dept::getId).filter(Objects::nonNull).toList();
                if (!gmDeptIds.isEmpty()) {
                    List<SysUser> gmUsers = userService.list(new LambdaQueryWrapper<SysUser>()
                            .in(SysUser::getDeptId, gmDeptIds)
                            .eq(SysUser::getStatus, 1));
                    if (starterId != null && gmUsers.stream().anyMatch(u -> starterId.equals(u.getId()) && roleUserIds.contains(u.getId()))) {
                        starterSelfHasRole = true;
                    }
                    List<String> gmLeaders = gmUsers.stream()
                            .filter(u -> roleUserIds.contains(u.getId()))
                            .filter(u -> starterId == null || !starterId.equals(u.getId()))
                            .map(u -> "user:" + u.getId())
                            .distinct()
                            .collect(Collectors.toList());
                    if (!gmLeaders.isEmpty()) {
                        log.debug("[DynamicHandlerResolver] 顶层部门向上汇报命中总经办: startDept={}, starterId={}, gmLeaders={}",
                                startDeptId, starterId, gmLeaders);
                        return gmLeaders;
                    }
                }
            }
            // 若发起人本人即为最高层主管（上方及总经办均无更高主管），兜底由本人处理避免最高负责人流程死锁
            if (starterSelfHasRole && starterId != null) {
                log.debug("[DynamicHandlerResolver] 发起人已为最高层级主管，兜底返回本人: starterId={}", starterId);
                return List.of("user:" + starterId);
            }
        }

        log.info("[DynamicHandlerResolver] 未在发起人部门链中找到匹配角色: startDept={}, roleId={}, starterId={}, skipSelfDept={}",
                startDeptId, roleId, starterId, skipStartDept);
        return Collections.emptyList();
    }

    private List<String> resolveDeptRole(String payload) {
        String[] parts = payload.split(":");
        if (parts.length != 2 || !parts[0].matches("\\d+") || !parts[1].matches("\\d+")) {
            return Collections.emptyList();
        }
        Long deptId = Long.parseLong(parts[0]);
        Long roleId = Long.parseLong(parts[1]);
        Set<Long> roleUserIds = findUserIdsByRoleId(roleId);
        if (roleUserIds.isEmpty()) {
            return Collections.emptyList();
        }
        return userService.list(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getDeptId, deptId)
                        .eq(SysUser::getStatus, 1))
                .stream()
                .filter(u -> roleUserIds.contains(u.getId()))
                .map(u -> "user:" + u.getId())
                .distinct()
                .collect(Collectors.toList());
    }

    private Long findDeptManagerRoleId() {
        Role role = roleService.getOne(new LambdaQueryWrapper<Role>()
                .eq(Role::getCode, DEPT_MANAGER_ROLE_CODE)
                .eq(Role::getStatus, 1)
                .last("LIMIT 1"));
        return role != null ? role.getId() : null;
    }

    private Set<Long> findUserIdsByRoleId(Long roleId) {
        return userRoleService.list(new LambdaQueryWrapper<UserRole>().eq(UserRole::getRoleId, roleId))
                .stream()
                .map(UserRole::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private Long extractStarterId(Map<String, Object> variables) {
        if (variables != null) {
            Long parsed = parseLong(variables.get(VAR_STARTER_ID));
            if (parsed != null) {
                return parsed;
            }
        }
        return SecurityUtils.getUserId();
    }

    private Long extractStarterDeptId(Map<String, Object> variables, Long starterId) {
        if (variables != null) {
            Long parsed = parseLong(variables.get(VAR_STARTER_DEPT_ID));
            if (parsed != null) {
                return parsed;
            }
        }
        if (starterId != null) {
            SysUser user = userService.getById(starterId);
            if (user != null && user.getDeptId() != null) {
                return user.getDeptId();
            }
        }
        return SecurityUtils.getDeptId();
    }

    private Long parseLong(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Number n) {
            return n.longValue();
        }
        String s = String.valueOf(val).trim();
        if (s.startsWith("user:")) {
            s = s.substring("user:".length());
        }
        if (s.matches("\\d+")) {
            return Long.parseLong(s);
        }
        return null;
    }
}
