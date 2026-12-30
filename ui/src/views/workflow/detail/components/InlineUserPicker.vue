<template>
  <!-- ========== 模式 A：旧版 Dialog（兼容回退） ========== -->
  <UserPickerDialog
    v-if="useDialog || showDialogMode"
    v-model="dialogVisible"
    :title="title"
    :multiple="multiple"
    @confirm="onDialogConfirm"
    @confirm-multiple="onDialogConfirmMulti"
  />

  <!-- ========== 模式 B：内嵌折叠面板（默认） ========== -->
  <div v-else class="inline-user-picker">
    <div
      class="picker-header"
      @click="expanded = !expanded"
    >
      <span class="picker-title">{{ title }}</span>
      <span class="picker-toggle">
        {{ expanded ? "收起" : "展开" }}
        <el-icon :size="14"><component :is="expanded ? ArrowUp : ArrowDown" /></el-icon>
      </span>
    </div>

    <div v-show="expanded" class="picker-body">
      <!-- 搜索 -->
      <div class="picker-search-row">
        <el-input
          v-model="searchKeyword"
          placeholder="输入姓名/账号快速搜索..."
          size="small"
          clearable
          class="picker-search"
        />
        <el-button
          size="small"
          text
          type="primary"
          @click="showDialogMode = true"
        >
          打开高级选人 →
        </el-button>
      </div>

      <!-- 快捷选人（真实用户列表，可见范围由当前用户角色的数据权限决定） -->
      <div v-loading="quickLoading" class="picker-section">
        <div class="picker-section-title">快捷选择</div>
        <div v-if="quickUsers.length > 0" class="quick-user-grid">
          <el-tag
            v-for="u in quickUsers"
            :key="u.id"
            size="default"
            class="quick-user-tag"
            effect="plain"
            @click="onQuickPick(u)"
          >
            {{ u.name }}
          </el-tag>
        </div>
        <div v-else-if="!quickLoading" class="picker-empty">未找到匹配用户</div>
        <div class="picker-more">仅展示前 20 条，按部门筛选/翻页请用「打开高级选人」。</div>
      </div>

      <el-divider style="margin: 8px 0" />

      <!-- 提示 -->
      <div class="picker-tip">
        <el-icon :size="14" color="var(--el-color-info)"><InfoFilled /></el-icon>
        <span>点击用户标签即可直接选择；如需按部门筛选或翻页，点击「打开高级选人」。</span>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * 内嵌式选人组件：在审批操作区就地展开选人，支持通过 useDialog=true 切换弹窗模式。
 *
 * @author sk
 */
import { computed, ref, watch } from "vue";
import { ArrowDown, ArrowUp, InfoFilled } from "@element-plus/icons-vue";
import UserAPI, { type UserItem } from "@/api/system/user";
import UserPickerDialog from "../UserPickerDialog.vue";

/* ==================== Props（与 UserPickerDialog 对齐） ==================== */
interface Props {
  /** 是否展开（v-model） */
  modelValue?: boolean;
  /** 面板标题（单选时：选择转办人/委派人；多选时：选择加签人/减签人）*/
  title?: string;
  /** 是否多选模式（加签/减签多选；转办/委派单选） */
  multiple?: boolean;
  /** 是否使用旧版 Dialog 模式（兼容回退开关）*/
  useDialog?: boolean;
  /** 已选择的用户（回显用）：单选传 id，多选传 Map */
  selectedIds?: string | Map<string, { id: string; name: string }>;
}
const props = withDefaults(defineProps<Props>(), {
  modelValue: false,
  title: "选择办理人",
  multiple: false,
  useDialog: false,
  selectedIds: undefined,
});

const emit = defineEmits<{
  (e: "update:modelValue", v: boolean): void;
  /** 单选确认回调（与 Dialog 兼容）: storageId = "user:123" */
  (e: "confirm", storageId: string, extra?: { handlerName: string; handlerId: string }): void;
  /** 多选确认回调（与 Dialog 兼容） */
  (e: "confirm-multiple", items: { storageId: string; handlerName: string; handlerId: string }[]): void;
  /** 内嵌模式下：勾选用户时实时回调（新增选中）*/
  (e: "pick-user", item: { id: string; name: string }): void;
  /** 内嵌模式下：移除勾选用户时实时回调 */
  (e: "remove-user", id: string): void;
}>();

/* ==================== 内嵌模式专用：简化版选人列表（真实接口） ==================== */
// 这里直接复用原 UserPickerDialog 的内部能力；通过代理其事件实现无缝兼容。
// 内嵌模式提供两种交互：
//   1) 折叠面板内直接展示 "部门树 + 搜索框 + 用户列表"（轻量版本）
//   2) 点击 "打开高级选人" 仍然弹出原 Dialog

/** 折叠面板是否展开 */
const expanded = computed({
  get: () => props.modelValue,
  set: (v) => emit("update:modelValue", v),
});

/** 快捷选人：真实用户列表（走 UserAPI，可见范围由当前用户角色的数据权限决定） */
const quickUsers = ref<{ id: string; name: string }[]>([]);
const quickLoading = ref(false);
const searchKeyword = ref("");
let searchTimer: ReturnType<typeof setTimeout> | null = null;

async function loadQuickUsers() {
  quickLoading.value = true;
  try {
    const res = await UserAPI.getPage({
      keywords: searchKeyword.value || undefined,
      pageNum: 1,
      pageSize: 20,
    } as any);
    const list: UserItem[] = (res as any)?.list ?? (res as any)?.records ?? [];
    quickUsers.value = list.map((u: any) => {
      const rawName = u.nickname || u.username || "";
      return {
        id: String(u.id),
        name: u.deptName && rawName ? `${u.deptName}-${rawName}` : rawName || "-",
      };
    });
  } catch {
    quickUsers.value = [];
  } finally {
    quickLoading.value = false;
  }
}

/** 展开面板时加载真实用户列表 */
watch(expanded, (v) => {
  if (v) void loadQuickUsers();
});

/** 关键词搜索防抖 */
watch(searchKeyword, () => {
  if (searchTimer) clearTimeout(searchTimer);
  searchTimer = setTimeout(() => void loadQuickUsers(), 300);
});

function onQuickPick(u: { id: string; name: string }) {
  if (props.multiple) {
    emit("pick-user", { id: u.id, name: u.name });
  } else {
    // 单选：立即确认并折叠
    emit("confirm", `user:${u.id}`, { handlerName: u.name, handlerId: u.id });
    expanded.value = false;
  }
}

/* ==================== Dialog 模式代理（保持兼容） ==================== */
const dialogVisible = computed({
  get: () => (props.useDialog || showDialogMode.value ? props.modelValue : false),
  set: (v) => emit("update:modelValue", v),
});

function onDialogConfirm(s: string, extra?: any) {
  emit("confirm", s, extra);
}
function onDialogConfirmMulti(items: any[]) {
  emit("confirm-multiple", items);
}

/* ==================== 显示模式切换 ==================== */
const showDialogMode = ref(false);
watch(showDialogMode, (v) => {
  if (v) {
    // 从内嵌模式切到 Dialog 模式：展开 Dialog
    emit("update:modelValue", true);
  }
});
/** 高级选人 Dialog 关闭后回到内嵌面板（保持展开），外层「选择办理人」按钮状态恢复正常 */
watch(dialogVisible, (v) => {
  if (showDialogMode.value && !v) {
    showDialogMode.value = false;
    expanded.value = true;
  }
});
</script>

<style scoped lang="scss">
.inline-user-picker {
  margin-top: 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-fill-color-light);
  overflow: hidden;
}

.picker-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  cursor: pointer;
  background: var(--el-bg-color);
  border-bottom: 1px solid var(--el-border-color-lighter);

  &:hover {
    background: var(--el-fill-color-lighter);
  }
}

.picker-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.picker-toggle {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  display: inline-flex;
  align-items: center;
  gap: 2px;
}

.picker-body {
  padding: 10px 12px;
}

.picker-search-row {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
  align-items: center;

  .picker-search {
    flex: 1;
  }
}

.picker-section {
  margin: 4px 0;

  .picker-section-title {
    font-size: 12px;
    color: var(--el-text-color-secondary);
    margin-bottom: 6px;
  }
}

.quick-user-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;

  .quick-user-tag {
    cursor: pointer;
    transition: all 0.15s;
    padding: 0 10px;

    &:hover {
      background: var(--el-color-primary-light-9);
      border-color: var(--el-color-primary-light-5);
      color: var(--el-color-primary);
    }
  }
}

.picker-empty {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  padding: 8px 0;
  text-align: center;
}

.picker-more {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 6px;
}

.picker-tip {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  padding: 6px 8px;
  background: var(--el-fill-color-lighter);
  border-radius: 4px;
  line-height: 1.5;
}
</style>
