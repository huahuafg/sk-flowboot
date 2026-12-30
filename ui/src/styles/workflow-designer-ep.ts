/**
 * warm-flow 设计器所需的 Element Plus 组件样式（按需聚合引入）
 *
 * 背景：宿主项目用 ElementPlusResolver 按需注入样式，但它只对模板中的
 * `<el-xxx>` 标签生效。设计器内部是从 'element-plus' 主入口「程序化 import」
 * 组件后经 `<component :is>` 动态渲染（见 ui/elementPlusAdapter.ts），
 * 绕过了 resolver 的样式注入，导致 tree-select/radio/switch 等组件「裸奔」，
 * 出现树形下拉叶子节点仍显示展开箭头、模型卡片错位等一系列样式问题。
 *
 * 官方设计器 demo 通过全量 `import 'element-plus/dist/index.css'` 规避该问题，
 * 但全量 css 会重置 :root 主题变量，可能覆盖宿主主题。故这里只聚合引入
 * 设计器真正用到的组件样式（编译版 css 仅引用 var(--el-*)，不重新定义 :root
 * 变量，因此不会破坏宿主主题），既修复渲染又不产生副作用。
 *
 * 注意：本文件由宿主维护（非 @wf 设计器内部文件），新增设计器用到的 EP 组件时在此补充。
 */

/* ---- 基础结构 / 弹层底座 ---- */
import "element-plus/theme-chalk/el-popper.css";
import "element-plus/theme-chalk/el-scrollbar.css";
import "element-plus/theme-chalk/el-overlay.css";
import "element-plus/theme-chalk/el-icon.css";

/* ---- 表单控件 ---- */
import "element-plus/theme-chalk/el-form.css";
import "element-plus/theme-chalk/el-form-item.css";
import "element-plus/theme-chalk/el-input.css";
import "element-plus/theme-chalk/el-input-number.css";
import "element-plus/theme-chalk/el-button.css";
import "element-plus/theme-chalk/el-switch.css";
import "element-plus/theme-chalk/el-checkbox.css";
import "element-plus/theme-chalk/el-checkbox-group.css";
import "element-plus/theme-chalk/el-radio.css";
import "element-plus/theme-chalk/el-radio-group.css";
import "element-plus/theme-chalk/el-radio-button.css";

/* ---- 选择器 / 树 ---- */
import "element-plus/theme-chalk/el-select.css";
import "element-plus/theme-chalk/el-select-dropdown.css";
import "element-plus/theme-chalk/el-option.css";
import "element-plus/theme-chalk/el-autocomplete.css";
import "element-plus/theme-chalk/el-tree.css";
import "element-plus/theme-chalk/el-tree-select.css";

/* ---- 日期时间 ---- */
import "element-plus/theme-chalk/el-date-picker.css";
import "element-plus/theme-chalk/el-time-picker.css";
import "element-plus/theme-chalk/el-time-select.css";

/* ---- 数据展示 ---- */
import "element-plus/theme-chalk/el-table.css";
import "element-plus/theme-chalk/el-table-column.css";
import "element-plus/theme-chalk/el-tag.css";
import "element-plus/theme-chalk/el-pagination.css";
import "element-plus/theme-chalk/el-empty.css";
import "element-plus/theme-chalk/el-badge.css";
import "element-plus/theme-chalk/el-tabs.css";
import "element-plus/theme-chalk/el-tab-pane.css";
import "element-plus/theme-chalk/el-card.css";

/* ---- 布局 ---- */
import "element-plus/theme-chalk/el-row.css";
import "element-plus/theme-chalk/el-col.css";
import "element-plus/theme-chalk/el-divider.css";

/* ---- 反馈 / 弹层 ---- */
import "element-plus/theme-chalk/el-dialog.css";
import "element-plus/theme-chalk/el-drawer.css";
import "element-plus/theme-chalk/el-tooltip.css";
import "element-plus/theme-chalk/el-message.css";
import "element-plus/theme-chalk/el-message-box.css";
import "element-plus/theme-chalk/el-notification.css";
import "element-plus/theme-chalk/el-loading.css";
import "element-plus/theme-chalk/el-alert.css";
import "element-plus/theme-chalk/el-dropdown.css";
