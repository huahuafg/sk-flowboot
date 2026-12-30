package com.sk.boot.flowengine.designer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.flowengine.designer.dto.HandlerFunDto;
import com.sk.boot.flowengine.designer.dto.HandlerQuery;
import com.sk.boot.flowengine.designer.dto.TreeFunDto;
import com.sk.boot.flowengine.designer.vo.HandlerFeedBackVo;
import com.sk.boot.flowengine.designer.vo.HandlerSelectVo;
import com.sk.boot.flowengine.handler.DynamicHandlerResolver;
import com.sk.boot.system.model.entity.Dept;
import com.sk.boot.system.model.entity.Role;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.DeptService;
import com.sk.boot.system.service.RoleService;
import com.sk.boot.system.service.UserService;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.dto.Tree;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 办理人选择实现（设计器-节点权限配置数据源）
 *
 * <p>对接系统用户、角色、部门、动态规则（含发起人本部门领导/上级部门领导/本部门指定角色/全部人员）
 * 及部门角色组合五类办理人，入库主键拼接前缀防止类型间冲突。</p>
 */
@Service
@RequiredArgsConstructor
public class SysHandlerSelectServiceImpl implements HandlerSelectService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final String TYPE_USER = "用户";
    private static final String TYPE_ROLE = "角色";
    private static final String TYPE_DEPT = "部门";
    private static final String TYPE_DYNAMIC = "动态规则";
    private static final String TYPE_DEPT_ROLE = "部门角色";

    private static final String PREFIX_USER = "user:";
    private static final String PREFIX_ROLE = "role:";
    private static final String PREFIX_DEPT = "dept:";

    private final RoleService roleService;
    private final DeptService deptService;
    private final UserService userService;
    private final DynamicHandlerResolver dynamicHandlerResolver;

    @Override
    public List<String> getHandlerType() {
        return Arrays.asList(TYPE_USER, TYPE_ROLE, TYPE_DEPT, TYPE_DYNAMIC, TYPE_DEPT_ROLE);
    }

    @Override
    public HandlerSelectVo getHandlerSelect(HandlerQuery query) {
        int pageNum = query.getPageNum() == null ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null ? 10 : query.getPageSize();
        String keyword = query.getHandlerName();
        String codeKeyword = query.getHandlerCode();
        String handlerType = query.getHandlerType();

        if (TYPE_ROLE.equals(handlerType)) {
            Page<Role> page = roleService.page(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Role>()
                    .eq(Role::getStatus, 1)
                    .like(StringUtils.hasText(keyword), Role::getName, keyword)
                    .like(StringUtils.hasText(codeKeyword), Role::getCode, codeKeyword)
                    .orderByAsc(Role::getSort));
            return getHandlerSelectVo(
                new HandlerFunDto<>(page.getRecords(), page.getTotal())
                    .setStorageId(role -> PREFIX_ROLE + role.getId())
                    .setHandlerCode(Role::getCode)
                    .setHandlerName(Role::getName)
                    .setGroupName(role -> TYPE_ROLE)
                    .setCreateTime(role -> formatTime(role.getCreateTime())));
        }

        if (TYPE_DEPT.equals(handlerType)) {
            List<Dept> filteredDepts = deptService.listAllActiveDeptsUnfiltered().stream()
                .filter(d -> !StringUtils.hasText(keyword) || (d.getName() != null && d.getName().toLowerCase().contains(keyword.trim().toLowerCase())))
                .filter(d -> !StringUtils.hasText(codeKeyword) || (d.getCode() != null && d.getCode().toLowerCase().contains(codeKeyword.trim().toLowerCase())))
                .collect(Collectors.toList());
            int from = Math.min((pageNum - 1) * pageSize, filteredDepts.size());
            int to = Math.min(from + pageSize, filteredDepts.size());
            return getHandlerSelectVo(
                new HandlerFunDto<>(filteredDepts.subList(from, to), filteredDepts.size())
                    .setStorageId(dept -> PREFIX_DEPT + dept.getId())
                    .setHandlerCode(Dept::getCode)
                    .setHandlerName(Dept::getName)
                    .setGroupName(dept -> TYPE_DEPT)
                    .setCreateTime(dept -> formatTime(dept.getCreateTime())));
        }

        if (TYPE_DYNAMIC.equals(handlerType)) {
            List<DynamicRuleItem> allRules = buildDynamicRules();
            if (StringUtils.hasText(keyword)) {
                String kw = keyword.trim().toLowerCase();
                allRules = allRules.stream()
                    .filter(r -> r.name().toLowerCase().contains(kw) || r.code().toLowerCase().contains(kw) || r.storageId().toLowerCase().contains(kw))
                    .collect(Collectors.toList());
            }
            if (StringUtils.hasText(codeKeyword)) {
                String ckw = codeKeyword.trim().toLowerCase();
                allRules = allRules.stream()
                    .filter(r -> r.code().toLowerCase().contains(ckw) || r.storageId().toLowerCase().contains(ckw))
                    .collect(Collectors.toList());
            }
            int from = Math.min((pageNum - 1) * pageSize, allRules.size());
            int to = Math.min(from + pageSize, allRules.size());
            List<DynamicRuleItem> pageList = allRules.subList(from, to);
            return getHandlerSelectVo(
                new HandlerFunDto<>(pageList, allRules.size())
                    .setStorageId(DynamicRuleItem::storageId)
                    .setHandlerCode(DynamicRuleItem::code)
                    .setHandlerName(DynamicRuleItem::name)
                    .setGroupName(DynamicRuleItem::group));
        }

        if (TYPE_DEPT_ROLE.equals(handlerType)) {
            List<Dept> allDepts = deptService.listAllActiveDeptsUnfiltered();
            List<Role> allRoles = roleService.list(new LambdaQueryWrapper<Role>()
                .eq(Role::getStatus, 1)
                .orderByAsc(Role::getSort));

            Long selectedDeptId = null;
            if (StringUtils.hasText(query.getGroupId()) && query.getGroupId().matches("\\d+")) {
                selectedDeptId = Long.parseLong(query.getGroupId());
            }
            List<Long> matchedDeptIds = resolveSubtreeDeptIds(allDepts, selectedDeptId);
            List<Dept> targetDepts = matchedDeptIds.isEmpty()
                ? allDepts
                : allDepts.stream().filter(d -> matchedDeptIds.contains(d.getId())).collect(Collectors.toList());

            List<DynamicRuleItem> combos = new ArrayList<>();
            for (Dept dept : targetDepts) {
                for (Role role : allRoles) {
                    if ("ROOT".equalsIgnoreCase(role.getCode())) {
                        continue;
                    }
                    String storageId = DynamicHandlerResolver.PREFIX_DEPT_ROLE + dept.getId() + ":" + role.getId();
                    String name = dept.getName() + " / " + role.getName();
                    String code = (dept.getCode() != null ? dept.getCode() : dept.getId()) + ":" + role.getCode();
                    boolean matchName = !StringUtils.hasText(keyword)
                            || name.toLowerCase().contains(keyword.trim().toLowerCase())
                            || code.toLowerCase().contains(keyword.trim().toLowerCase());
                    boolean matchCode = !StringUtils.hasText(codeKeyword)
                            || code.toLowerCase().contains(codeKeyword.trim().toLowerCase())
                            || storageId.toLowerCase().contains(codeKeyword.trim().toLowerCase());
                    if (matchName && matchCode) {
                        combos.add(new DynamicRuleItem(storageId, code, name, dept.getName()));
                    }
                }
            }
            int from = Math.min((pageNum - 1) * pageSize, combos.size());
            int to = Math.min(from + pageSize, combos.size());
            List<DynamicRuleItem> pageList = combos.subList(from, to);

            TreeFunDto<Dept> treeFunDto = new TreeFunDto<>(allDepts)
                .setId(dept -> String.valueOf(dept.getId()))
                .setName(Dept::getName)
                .setParentId(dept -> String.valueOf(dept.getParentId()));

            return getHandlerSelectVo(
                new HandlerFunDto<>(pageList, combos.size())
                    .setStorageId(DynamicRuleItem::storageId)
                    .setHandlerCode(DynamicRuleItem::code)
                    .setHandlerName(DynamicRuleItem::name)
                    .setGroupName(DynamicRuleItem::group),
                treeFunDto);
        }

        // 默认按启用用户查询，左侧树提供部门（含子部门）筛选
        List<Dept> allDepts = deptService.listAllActiveDeptsUnfiltered();
        Long deptId = null;
        if (StringUtils.hasText(query.getGroupId()) && query.getGroupId().matches("\\d+")) {
            deptId = Long.parseLong(query.getGroupId());
        }
        List<Long> deptScopeIds = resolveSubtreeDeptIds(allDepts, deptId);
        Page<SysUser> page = userService.page(new Page<>(pageNum, pageSize),
            new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getStatus, 1)
                .in(!deptScopeIds.isEmpty(), SysUser::getDeptId, deptScopeIds)
                .like(StringUtils.hasText(codeKeyword), SysUser::getUsername, codeKeyword)
                .and(StringUtils.hasText(keyword), w -> w
                    .like(SysUser::getNickname, keyword)
                    .or()
                    .like(SysUser::getUsername, keyword))
                .orderByAsc(SysUser::getId));

        TreeFunDto<Dept> treeFunDto = new TreeFunDto<>(allDepts)
            .setId(dept -> String.valueOf(dept.getId()))
            .setName(Dept::getName)
            .setParentId(dept -> String.valueOf(dept.getParentId()));

        return getHandlerSelectVo(
            new HandlerFunDto<>(page.getRecords(), page.getTotal())
                .setStorageId(user -> PREFIX_USER + user.getId())
                .setHandlerCode(SysUser::getUsername)
                .setHandlerName(user -> StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername())
                .setGroupName(user -> TYPE_USER)
                .setCreateTime(user -> formatTime(user.getCreateTime())),
            treeFunDto);
    }

    @Override
    public List<HandlerFeedBackVo> handlerFeedback(List<String> storageIds) {
        List<HandlerFeedBackVo> result = new ArrayList<>();
        if (storageIds == null || storageIds.isEmpty()) {
            return result;
        }
        Map<String, String> nameMap = new HashMap<>();

        List<Long> roleIds = extractIds(storageIds, PREFIX_ROLE);
        if (!roleIds.isEmpty()) {
            roleService.listByIds(roleIds).forEach(role -> nameMap.put(PREFIX_ROLE + role.getId(), role.getName()));
        }
        List<Long> deptIds = extractIds(storageIds, PREFIX_DEPT);
        if (!deptIds.isEmpty()) {
            deptService.listByIds(deptIds).forEach(dept -> nameMap.put(PREFIX_DEPT + dept.getId(), dept.getName()));
        }
        List<Long> userIds = extractIds(storageIds, PREFIX_USER);
        if (!userIds.isEmpty()) {
            userService.listByIds(userIds).forEach(user ->
                nameMap.put(PREFIX_USER + user.getId(), StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername()));
        }

        for (String storageId : storageIds) {
            String resolved = nameMap.get(storageId);
            if (!StringUtils.hasText(resolved)) {
                resolved = dynamicHandlerResolver.resolveLabel(storageId);
            }
            result.add(new HandlerFeedBackVo(storageId, resolved != null ? resolved : ""));
        }
        return result;
    }

    private List<DynamicRuleItem> buildDynamicRules() {
        List<DynamicRuleItem> rules = new ArrayList<>();
        rules.add(new DynamicRuleItem(
            DynamicHandlerResolver.ALL_FLAG, "ALL", "全部人员（允许所有角色/用户发起）", "发起权限"));
        rules.add(new DynamicRuleItem(
            DynamicHandlerResolver.DYN_STARTER_DEPT_LEADER, "STARTER_DEPT_LEADER",
            "发起人本部门领导（无则向上级部门查找）", "动态办理人"));
        rules.add(new DynamicRuleItem(
            DynamicHandlerResolver.DYN_STARTER_PARENT_DEPT_LEADER, "STARTER_PARENT_DEPT_LEADER",
            "发起人上级部门领导", "动态办理人"));
        rules.add(new DynamicRuleItem(
            DynamicHandlerResolver.DYN_STARTER, "STARTER",
            "流程发起人本人", "动态办理人"));
        rules.add(new DynamicRuleItem(
            DynamicHandlerResolver.DYN_STARTER_DEPT_MEMBERS, "STARTER_DEPT_MEMBERS",
            "发起人本部门全员", "动态办理人"));

        List<Role> activeRoles = roleService.list(new LambdaQueryWrapper<Role>()
            .eq(Role::getStatus, 1)
            .orderByAsc(Role::getSort));
        for (Role role : activeRoles) {
            if ("ROOT".equalsIgnoreCase(role.getCode()) || "ADMIN".equalsIgnoreCase(role.getCode())) {
                continue;
            }
            rules.add(new DynamicRuleItem(
                DynamicHandlerResolver.PREFIX_STARTER_DEPT_ROLE + role.getId(),
                "STARTER_DEPT_" + role.getCode(),
                "发起人本部门-" + role.getName() + "（无则向上查找）",
                "本部门按角色"));
        }
        return rules;
    }

    private record DynamicRuleItem(String storageId, String code, String name, String group) {}

    private List<Long> resolveSubtreeDeptIds(List<Dept> allDepts, Long rootDeptId) {
        if (rootDeptId == null || allDepts == null || allDepts.isEmpty()) {
            return Collections.emptyList();
        }
        String token = String.valueOf(rootDeptId);
        List<Long> ids = new ArrayList<>();
        for (Dept d : allDepts) {
            if (d == null || d.getId() == null) {
                continue;
            }
            if (rootDeptId.equals(d.getId())) {
                ids.add(d.getId());
                continue;
            }
            if (StringUtils.hasText(d.getTreePath())) {
                boolean inSubtree = Arrays.stream(d.getTreePath().split(","))
                        .map(String::trim)
                        .anyMatch(token::equals);
                if (inSubtree) {
                    ids.add(d.getId());
                }
            } else if (rootDeptId.equals(d.getParentId())) {
                ids.add(d.getId());
            }
        }
        return ids.isEmpty() ? List.of(rootDeptId) : ids;
    }

    private List<Long> extractIds(List<String> storageIds, String prefix) {
        return storageIds.stream()
            .filter(id -> id != null && id.startsWith(prefix))
            .map(id -> id.substring(prefix.length()))
            .filter(id -> id.matches("\\d+"))
            .map(Long::parseLong)
            .distinct()
            .collect(Collectors.toList());
    }

    private String formatTime(java.time.LocalDateTime time) {
        return time == null ? null : FORMATTER.format(time);
    }
}
