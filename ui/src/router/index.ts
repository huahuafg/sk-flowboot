import type { App } from "vue";
import { createRouter, createWebHashHistory, type RouteRecordRaw } from "vue-router";

export const Layout = () => import("@/layouts/index.vue");

// 静态路由
export const constantRoutes: RouteRecordRaw[] = [
  {
    path: "/redirect",
    component: Layout,
    meta: { hidden: true },
    children: [
      {
        path: "/redirect/:path(.*)",
        component: () => import("@/views/redirect.vue"),
      },
    ],
  },

  {
    path: "/login",
    component: () => import("@/views/login/index.vue"),
    meta: { hidden: true },
  },

  // 微信开放平台扫码登录回调页与首次登录绑定页（未登录可访问）
  {
    path: "/social-callback",
    component: () => import("@/views/social/callback.vue"),
    meta: { hidden: true },
  },
  {
    path: "/social-bind",
    component: () => import("@/views/social/bind.vue"),
    meta: { hidden: true },
  },

  {
    path: "/",
    name: "/",
    component: Layout,
    redirect: "/dashboard",
    children: [
      {
        path: "dashboard",
        component: () => import("@/views/dashboard/index.vue"),
        // 用于 keep-alive 功能，需要与 SFC 中自动推导或显式声明的组件名称一致
        // 参考文档: https://cn.vuejs.org/guide/built-ins/keep-alive.html#include-exclude
        name: "Dashboard",
        meta: {
          title: "首页",
          icon: "homepage",
          affix: true,
          keepAlive: true,
        },
      },
      {
        path: "401",
        component: () => import("@/views/error/401.vue"),
        meta: { hidden: true },
      },
      {
        path: "404",
        component: () => import("@/views/error/404.vue"),
        meta: { hidden: true },
      },
      {
        path: "profile",
        name: "Profile",
        component: () => import("@/views/profile/index.vue"),
        meta: { title: "个人中心", icon: "user", hidden: true },
      },
      {
        path: "profile/notice",
        name: "MyNotice",
        component: () => import("@/views/profile/notice/index.vue"),
        meta: { title: "我的通知", icon: "user", hidden: true },
      },
    ],
  },

  // 流程详情页：仅作为列表/通知跳转的目标路由，不展示在侧边菜单中
  // （原动态菜单 1007「审批详情」已删除，改由静态路由承载，保证跳转不 404）
  {
    path: "/workflow/detail/:id",
    name: "WorkflowDetail",
    component: Layout,
    meta: { hidden: true, activeMenu: "/approval/todo" },
    children: [
      {
        path: "",
        name: "WorkflowDetailView",
        component: () => import("@/views/workflow/detail/index.vue"),
        meta: { title: "流程详情", hidden: true },
      },
    ],
  },

  // 兼容旧菜单路由跳转（菜单拆分至「审批中心」与「业务管理/请假业务」后防止旧链接 404）
  { path: "/workflow/start", redirect: "/approval/start", meta: { hidden: true } },
  { path: "/workflow/todo", redirect: "/approval/todo", meta: { hidden: true } },
  { path: "/workflow/done", redirect: "/approval/done", meta: { hidden: true } },
  { path: "/workflow/copyto", redirect: "/approval/copyto", meta: { hidden: true } },
  { path: "/workflow/leave", redirect: "/biz/leave/list", meta: { hidden: true } },
];

/**
 * 创建路由
 */
const router = createRouter({
  history: createWebHashHistory(),
  routes: constantRoutes,
  // 刷新时，滚动条位置还原
  scrollBehavior: () => ({ left: 0, top: 0 }),
});

// 全局注册 router
export function setupRouter(app: App<Element>) {
  app.use(router);
}

export default router;
