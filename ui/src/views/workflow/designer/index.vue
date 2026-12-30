<template>
  <div class="workflow-designer-page">
    <FlowDesigner
      :key="designerKey"
      :definition-id="definitionId"
      :disabled="isPreview"
      :allow-edit-published="!isPreview"
      :only-design-show="isPreview"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, getCurrentInstance, onMounted } from "vue";
import { useRoute } from "vue-router";
import FlowDesigner from "@wf/components/design/FlowDesigner.vue";
import { createHttpProvider, setupDataProvider } from "@wf/data";
import { ensureDesignerInstalled } from "./setupDesigner";
// 补齐设计器内部「程序化 import + component :is」渲染的 EP 组件样式
// （宿主按需注入只对模板 <el-xxx> 生效，覆盖不到这里）
import "@/styles/workflow-designer-ep";

// 设计器插件（UI 适配器 + wf-* 中性组件）延迟到本页装配，须在渲染 FlowDesigner 前完成
ensureDesignerInstalled(getCurrentInstance()!.appContext.app);

const route = useRoute();

/** 从 URL 读取流程定义 ID（编辑/预览时传入）。
 * 注意：雪花 ID 超过 JS Number.MAX_SAFE_INTEGER，必须保持字符串，
 * 严禁 Number() 转换，否则末尾精度丢失导致后端查不到定义 */
const definitionId = computed(() => {
  const id = route.query.id;
  return id ? String(id) : null;
});

/** 是否只读模式（预览） */
const isPreview = computed(() => route.query.mode === "preview");

/** 每次 id 变化强制重建 FlowDesigner，确保重新 queryDef 加载 */
const designerKey = computed(() => definitionId.value || "new");

// 设计器对接后端 /warm-flow/** 接口，流程定义经 Warm-Flow 引擎真实入库
onMounted(() => {
  setupDataProvider(createHttpProvider());
});
</script>

<style scoped lang="scss">
.workflow-designer-page {
  // 不设固定高度、不设 overflow：页面随内容自然撑开，
  // 由宿主主布局（最外层）提供唯一滚动条，避免页面级/内部双滚动
  width: 100%;
  min-height: 100%;
  // 继承宿主主色（element-plus --el-color-primary 已由宿主统一注入）
}
</style>

<style lang="scss">
/* 设计器页面强制对齐宿主字号规范：
   设计器自带样式加载晚于宿主全局覆盖，此处以页面级规则兑底，
   保证表格/表单/控件字号与业务页面一致 */
.workflow-designer-page {
  font-size: 14px;

  .el-table {
    font-size: 14px;

    th.el-table__cell {
      font-size: 13px;
    }

    td.el-table__cell {
      font-size: 14px;
    }
  }

  .el-form-item__label {
    font-size: 13px;
    font-weight: 400;
  }

  .el-input__inner,
  .el-textarea__inner {
    font-size: 14px;
  }

  .el-radio__label,
  .el-checkbox__label {
    font-size: 14px;
  }
}

/* select/tree-select 下拉面板 teleport 到 body，不受页面容器限制；
   与宿主 element-plus-overrides 同值叠加，防止设计器样式干扰 */
.el-select-dropdown__item {
  font-size: 14px;
}

.el-select__popper .el-tree-node__content {
  font-size: 14px;
}
</style>
