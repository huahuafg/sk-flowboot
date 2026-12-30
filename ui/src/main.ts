import { createApp } from "vue";
import App from "./App.vue";

import "element-plus/theme-chalk/dark/css-vars.css";
import "@/styles/index.scss";
// warm-flow 设计器全局样式已下沉到设计器页面懒加载（见 views/workflow/designer/setupDesigner.ts）
import "uno.css";
import "animate.css";

import { setupDirective } from "@/directives";
import { setupRouter } from "@/router";
import { setupStore } from "@/stores";
import { setupI18n } from "@/lang";
import * as ElementPlusIcons from "@element-plus/icons-vue";
import { setupPermissionGuard } from "@/router/guards/permission";
import { setupSse } from "@/composables";

const app = createApp(App);

setupDirective(app);
setupI18n(app);
setupRouter(app);
setupStore(app);

// warm-flow 设计器已改为进入设计器页面时延迟装配（setupDesigner.ts）

setupPermissionGuard();
setupSse();

app.mount("#app");

// Element Plus 图标全量注册（模板中按名称字符串解析，无法按需）：
// 延迟到挂载后的微任务执行，避免阻塞首屏；路由首跳为异步导航，
// 布局渲染时图标已就绪
queueMicrotask(() => {
  Object.entries(ElementPlusIcons).forEach(([name, comp]) => app.component(name, comp));
});
