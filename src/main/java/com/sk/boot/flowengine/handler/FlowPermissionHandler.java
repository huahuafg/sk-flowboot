package com.sk.boot.flowengine.handler;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.model.entity.UserRole;
import com.sk.boot.system.service.UserRoleService;
import com.sk.boot.system.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.handler.PermissionHandler;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 流程引擎办理人权限处理器
 *
 * <p>实现 Warm-Flow 的 PermissionHandler 接口，用于：
 * <ul>
 *   <li>获取当前登录用户的权限标识（user:id / role:id / dept:id）</li>
 *   <li>将节点配置的权限标识（role:4 / dept:2）转换为实际用户 ID</li>
 *   <li>提供当前办理人唯一标识</li>
 * </ul>
 *
 * @author sk
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlowPermissionHandler implements PermissionHandler {

    private final UserService userService;
    private final UserRoleService userRoleService;
    private final DynamicHandlerResolver dynamicHandlerResolver;

    /**
     * 当前办理人权限标识集合
     * 返回当前登录用户的所有权限标识：user:{id}, role:{id}, dept:{id}
     */
    @Override
    public List<String> permissions() {
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        result.add("user:" + userId);

        // 查询用户角色
        List<UserRole> userRoles = userRoleService.list(
                new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, userId));
        for (UserRole ur : userRoles) {
            result.add("role:" + ur.getRoleId());
        }

        // 部门标识
        Long deptId = SecurityUtils.getDeptId();
        if (deptId != null) {
            result.add("dept:" + deptId);
        }
        return result;
    }

    /**
     * 获取当前办理人唯一标识（用户ID纯字符串，用于写入flow_his_task.approver等展示字段，前端会按ID解析为部门-姓名）
     */
    @Override
    public String getHandler() {
        Long userId = SecurityUtils.getUserId();
        return userId != null ? String.valueOf(userId) : null;
    }

    /**
     * 转换办理人标识为实际用户 ID
     *
     * <p>将节点配置的权限标识（如 role:4、dept:2）转换为具体的用户 ID 列表，
     * 以便流程引擎创建任务时分配给正确的用户。
     *
     * @param permissions 节点配置的权限标识列表
     * @return 用户 ID 列表（格式：user:{id}）
     */
    @Override
    public List<String> convertPermissions(List<String> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            return permissions;
        }
        List<String> expandedPerms = new ArrayList<>();
        for (String raw : permissions) {
            if (StrUtil.isBlank(raw)) {
                continue;
            }
            expandedPerms.addAll(dynamicHandlerResolver.splitPermissionFlags(raw));
        }
        List<String> result = new ArrayList<>();
        for (String perm : expandedPerms) {
            if (StrUtil.isBlank(perm)) {
                continue;
            }
            // 直接是 user: 前缀的，保留原样
            if (perm.startsWith("user:")) {
                result.add(perm);
                continue;
            }
            // role: 前缀 → 查询该角色下所有启用用户
            if (perm.startsWith("role:")) {
                String roleIdStr = perm.substring("role:".length()).trim();
                if (!roleIdStr.matches("\\d+")) {
                    continue;
                }
                List<Long> roleUserIds = userRoleService.list(
                        new LambdaQueryWrapper<UserRole>().eq(UserRole::getRoleId, Long.parseLong(roleIdStr)))
                        .stream()
                        .map(UserRole::getUserId)
                        .distinct()
                        .toList();
                if (!roleUserIds.isEmpty()) {
                    List<SysUser> activeUsers = userService.list(
                            new LambdaQueryWrapper<SysUser>()
                                    .in(SysUser::getId, roleUserIds)
                                    .eq(SysUser::getStatus, 1));
                    for (SysUser user : activeUsers) {
                        result.add("user:" + user.getId());
                    }
                }
                continue;
            }
            // dept: 前缀 → 查询该部门下所有启用用户
            if (perm.startsWith("dept:")) {
                String deptIdStr = perm.substring("dept:".length()).trim();
                if (!deptIdStr.matches("\\d+")) {
                    continue;
                }
                List<SysUser> users = userService.list(
                        new LambdaQueryWrapper<SysUser>()
                                .eq(SysUser::getDeptId, Long.parseLong(deptIdStr))
                                .eq(SysUser::getStatus, 1));
                for (SysUser user : users) {
                    result.add("user:" + user.getId());
                }
                continue;
            }
            // dept_role:{deptId}:{roleId} 前缀 → 精确查询指定部门下指定角色的启用用户
            if (perm.startsWith(DynamicHandlerResolver.PREFIX_DEPT_ROLE)) {
                result.addAll(dynamicHandlerResolver.resolveExpression(perm, null));
                continue;
            }
            // 仅用于开始节点发起权限的 all:ALL 或未命中任何人的动态规则 dyn:* 不作为字面量写入审批人表
            if (DynamicHandlerResolver.ALL_FLAG.equalsIgnoreCase(perm)
                    || perm.startsWith(DynamicHandlerResolver.PREFIX_DYN)) {
                continue;
            }
            // 未知格式，保留原样
            result.add(perm);
        }
        log.debug("[FlowPermissionHandler] convertPermissions: {} -> {}", permissions, result);
        return result.stream().distinct().collect(Collectors.toList());
    }
}