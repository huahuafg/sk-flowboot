import type { RouteRecordRaw } from "vue-router";
import router from "@/router";
import { usePermissionStore, useUserStore } from "@/stores";

/**
 * 路由权限守卫
 *
 * 处理登录验证、动态路由生成、404检测等
 */
export function setupPermissionGuard() {
  const socialPaths = ["/social-callback", "/social-bind"];
  const whiteList = ["/login", ...socialPaths];

  router.beforeEach(async (to, _from) => {
    try {
      // 微信扫码回调与首次绑定页始终无条件放行，避免旧/过期 token 触发 401 踢回登录页
      if (socialPaths.includes(to.path)) {
        return;
      }

      const isLoggedIn = useUserStore().isLoggedIn();

      // 未登录处理
      if (!isLoggedIn) {
        if (whiteList.includes(to.path)) {
          return;
        }
        return `/login?redirect=${encodeURIComponent(to.fullPath)}`;
      }

      // 已登录访问登录页，重定向到首页
      if (to.path === "/login") {
        return { path: "/" };
      }

      const permissionStore = usePermissionStore();
      const userStore = useUserStore();

      // 动态路由生成
      if (!permissionStore.isRouteGenerated) {
        if (!userStore.userInfo?.roles?.length) {
          await userStore.getUserInfo();
        }

        const dynamicRoutes = await permissionStore.generateRoutes();
        dynamicRoutes.forEach((route: RouteRecordRaw) => {
          router.addRoute(route);
        });

        return { ...to, replace: true };
      }

      // 路由 404 检查
      if (to.matched.length === 0) {
        // 从登录页跳转且目标路径无效，回退首页（避免不同用户权限不同导致的 404）
        if (_from.path === "/login") {
          return { path: "/", replace: true };
        }
        return "/404";
      }

      // 动态标题
      const title = (to.params.title as string) || (to.query.title as string);
      if (title) {
        to.meta.title = title;
      }
    } catch (error) {
      console.error("Route guard error:", error);
      const userStore = useUserStore();

      // 登录刚成功时(保护期)守卫内部报错，往往是陈旧请求的 401 联动导致，
      // 不应抹掉刚写入的 token 并把用户拉回登录页。回到首页重新触发导航，
      // 以便重新走一遍动态路由生成流程。
      if (userStore.isLoginProtected()) {
        return { path: "/", replace: true };
      }

      await userStore.resetAllState();
      return "/login";
    }
  });
}
