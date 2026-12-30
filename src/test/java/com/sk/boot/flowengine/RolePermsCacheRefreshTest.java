package com.sk.boot.flowengine;

import com.sk.boot.system.service.RoleMenuService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 角色权限缓存刷新：库中菜单权限码（sys_menu.perm）直接变更后，通过应用自身入口重建 Redis 缓存。
 */
@SpringBootTest
@ActiveProfiles("dev")
class RolePermsCacheRefreshTest {

    @Autowired
    private RoleMenuService roleMenuService;

    @Test
    void refreshAndVerifyFlowPerms() {
        roleMenuService.refreshRolePermsCache();

        Set<String> adminPerms = roleMenuService.getRolePermsByRoleCodes(Set.of("ADMIN"));
        System.out.println("ADMIN perms contain flow: " + adminPerms.stream().filter(p -> p.startsWith("flow:") || p.startsWith("sys:codegen")).toList());
        assertTrue(adminPerms.contains("flow:instance:admin"), "ADMIN 应拥有 flow:instance:admin");
        assertTrue(adminPerms.contains("flow:design:edit"), "ADMIN 应拥有 flow:design:edit");
        assertTrue(adminPerms.contains("flow:def:list"), "ADMIN 应拥有 flow:def:list");
        assertTrue(adminPerms.contains("flow:def:edit"), "ADMIN 应拥有 flow:def:edit");

        Set<String> flowAdminPerms = roleMenuService.getRolePermsByRoleCodes(Set.of("flow_admin"));
        assertTrue(flowAdminPerms.contains("flow:instance:admin"), "flow_admin 应拥有 flow:instance:admin");
        assertTrue(flowAdminPerms.contains("flow:def:delete"), "flow_admin 应拥有 flow:def:delete");

        Set<String> managerPerms = roleMenuService.getRolePermsByRoleCodes(Set.of("DEPT_MANAGER"));
        assertTrue(managerPerms.stream().noneMatch(p -> p.startsWith("flow:")),
                "普通业务角色 DEPT_MANAGER 不应拥有任何 flow: 管理权限，实际: " + managerPerms);
    }
}
