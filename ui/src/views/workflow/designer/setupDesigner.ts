/**
 * warm-flow 设计器延迟装配
 *
 * 设计器插件（含 logicflow 画布、图标集、wf-* 中性组件）体积较大，
 * 原先在 main.ts 同步安装会拖慢首屏。现改为进入设计器页面时才装配：
 * 页面路由组件本身即懒加载 chunk，设计器依赖随之按需加载。
 */
import type { App } from "vue";
import { setUiAdapter } from "@wf/ui/uiAdapter";
import elementPlusAdapter from "@wf/ui/elementPlusAdapter";
import WarmFlowDesigner from "@wf/designer";
// 设计器全局样式（修饰下拉树 popper、表单、表格等），随插件一并延迟加载
import "@wf/assets/styles/index.scss";

let installed = false;

/** 安装设计器插件（幂等）：须在渲染 FlowDesigner 前调用 */
export function ensureDesignerInstalled(app: App): void {
  if (installed) return;
  // 注册 Element Plus UI 适配器（须在 app.use 前调用）
  setUiAdapter(elementPlusAdapter);
  app.use(WarmFlowDesigner);
  installed = true;
}
