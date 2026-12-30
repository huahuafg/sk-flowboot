<template>
  <el-dialog v-model="visible" :title="title" width="760px" top="8vh" @closed="handleClose">
    <div v-loading="loading" class="user-picker-body">
      <!-- 筛选区 -->
      <el-form :inline="true" :model="filters" size="small" class="filter-bar">
        <el-form-item label="部门">
          <el-tree-select
            v-model="filters.deptId"
            :data="deptOptions"
            :props="{ label: 'label', value: 'value', children: 'children' } as any"
            placeholder="全部（按权限）"
            check-strictly
            clearable
            style="min-width: 220px"
            @change="handleFilterChange"
          />
        </el-form-item>
        <el-form-item label="关键词">
          <el-input
            v-model="filters.keywords"
            placeholder="姓名/账号/部门搜索"
            clearable
            style="width: 260px"
            @keyup.enter="handleSearch"
            @clear="handleSearch"
          >
            <template #append>
              <el-button @click="handleSearch">搜索</el-button>
            </template>
          </el-input>
        </el-form-item>
      </el-form>

      <div class="pick-hint-bar">
        <el-icon><InfoFilled /></el-icon>
        <span>人员范围由您的角色数据权限决定，如需查看更多人员请联系管理员调整</span>
      </div>

      <!-- 表格 -->
      <el-table
        :data="tableData"
        :max-height="420"
        highlight-current-row
        @current-change="handleCurrentChange"
        @row-click="handleRowClick"
        @row-dblclick="handleRowDblClick"
      >
        <el-table-column v-if="multiple" width="52" label="" align="center">
          <template #default="scope">
            <el-checkbox
              :model-value="selectedMap.has(scope.row.storageId)"
              @change="(v: any) => toggleSelect(scope.row as any, v)"
            />
          </template>
        </el-table-column>
        <el-table-column v-else width="52" label="" align="center">
          <template #default="scope">
            <!-- 选中值与行值相等时勾选；点击行任意位置即可选中 -->
            <el-radio
              :model-value="selectedId"
              :label="scope.row.storageId"
              class="hide-label"
            />
          </template>
        </el-table-column>
        <el-table-column label="姓名" min-width="220">
          <template #default="scope">
            <span class="handler-name">{{ scope.row.handlerName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="handlerCode" label="登录账号" min-width="140" />
        <el-table-column prop="groupName" label="所属部门" min-width="160" />
        <el-table-column prop="roleNames" label="角色" min-width="180" show-overflow-tooltip>
          <template #default="scope">
            {{ scope.row.roleNames || "-" }}
          </template>
        </el-table-column>
      </el-table>

      <!-- 分页 -->
      <div v-if="total > 0" class="table-footer">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          small
          layout="total, sizes, prev, pager, next"
          @size-change="handlePageChange"
          @current-change="handlePageChange"
        />
      </div>

      <!-- 多选已选摘要 -->
      <div v-if="multiple && Array.from(selectedMap.values()).length > 0" class="selected-summary">
        <span>已选 {{ Array.from(selectedMap.values()).length }} 人：</span>
        <el-tag
          v-for="r in Array.from(selectedMap.values()).slice(0, 5)"
          :key="r.storageId"
          closable
          size="small"
          class="mr-6"
          type="primary"
          @close="toggleSelect(r, false)"
        >
          {{ r.handlerName }}
        </el-tag>
        <span v-if="Array.from(selectedMap.values()).length > 5" class="more-hint">
          …等 {{ Array.from(selectedMap.values()).length }} 项
        </span>
      </div>
    </div>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :disabled="!canConfirm" @click="handleConfirm">确定</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { InfoFilled } from "@element-plus/icons-vue";
import UserAPI, { type UserItem } from "@/api/system/user";
import DeptAPI from "@/api/system/dept";
import type { OptionItem } from "@/api/common";

interface HandlerRow {
  storageId: string;       // 固定格式 "user:${id}"
  handlerId: string;       // 纯用户 ID
  handlerType: "user";     // 永远是 user（不再支持 role/dept 作为目标）
  handlerName: string;     // 显示名称：部门-姓名
  handlerCode: string;     // 登录账号
  groupName: string;       // 所属部门
  roleNames?: string;      // 角色，逗号分隔（展示用）
}

const props = defineProps<{
  modelValue: boolean;
  title?: string;
  multiple?: boolean;
}>();

interface ConfirmItem {
  storageId: string;
  handlerId: string;
  handlerName: string;
  handlerType: "user";
}
const emit = defineEmits<{
  (e: "update:modelValue", v: boolean): void;
  /** 单选：返回带 user: 前缀的 storageId */
  (e: "confirm", storageId: string, extra?: { handlerName: string; handlerId: string }): void;
  /** 多选：返回完整 items 数组（包含 handlerName 以便上层渲染）*/
  (e: "confirmMultiple", items: ConfirmItem[]): void;
}>();

/* ---------- 响应式 ---------- */
const visible = ref(false);
const loading = ref(false);

const filters = reactive<{ deptId: string | number | undefined; keywords: string }>({
  deptId: undefined,
  keywords: "",
});
const pageNum = ref(1);
const pageSize = ref(10);
const total = ref(0);
const tableData = ref<HandlerRow[]>([]);

const deptOptions = ref<OptionItem[]>([]);

const selectedId = ref("");
const selectedMap = reactive<Map<string, HandlerRow>>(new Map());

const canConfirm = computed(() => {
  if (props.multiple) return selectedMap.size > 0;
  return !!selectedId.value;
});

/* ---------- 父组件交互 ---------- */
watch(
  () => props.modelValue,
  async (v) => {
    visible.value = v;
    if (v) {
      selectedId.value = "";
      selectedMap.clear();
      filters.deptId = undefined;
      filters.keywords = "";
      pageNum.value = 1;
      // 先拉部门下拉（只拉一次，懒加载）
      if (deptOptions.value.length === 0) {
        try {
          const res = await DeptAPI.getOptions();
          deptOptions.value = (Array.isArray(res) ? res : (res as any)?.data || []) as OptionItem[];
        } catch {
          deptOptions.value = [];
        }
      }
      void loadList();
    }
  },
  // immediate：从内嵌面板切到 Dialog 模式时组件以 modelValue=true 挂载，需立即初始化并打开
  { immediate: true }
);

watch(
  () => props.multiple,
  () => {
    selectedMap.clear();
    selectedId.value = "";
  }
);

function handleClose() {
  emit("update:modelValue", false);
}

/* ---------- 筛选事件 ---------- */
function handleFilterChange() {
  pageNum.value = 1;
  void loadList();
}

function handleSearch() {
  pageNum.value = 1;
  void loadList();
}

function handlePageChange() {
  void loadList();
}

/* ---------- 列表加载：只拉用户（严格受后端数据权限约束）---------- */
async function loadList() {
  loading.value = true;
  try {
    // UserQueryParams 带 keywords + deptId + pageNum/pageSize
    // 后端 @DataPermission 自动过滤：普通用户只能看到本部门及以下的人员
    const res = await UserAPI.getPage({
      keywords: filters.keywords || undefined,
      deptId: filters.deptId != null ? String(filters.deptId) : undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    } as any);
    const list: UserItem[] = (res as any)?.list ?? (res as any)?.records ?? [];
    total.value = (res as any)?.total ?? 0;
    tableData.value = list.map((u: any) => {
      const rawName = u.nickname || u.username || "";
      const name = u.deptName && rawName ? `${u.deptName}-${rawName}` : rawName;
      return {
        storageId: `user:${u.id}`,
        handlerId: String(u.id),
        handlerType: "user",
        handlerName: name || "-",
        handlerCode: u.username || String(u.id),
        groupName: u.deptName || "-",
        roleNames: u.roleNames,
      } satisfies HandlerRow;
    });
  } catch {
    tableData.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

/* ---------- 选择逻辑 ---------- */
function handleCurrentChange(row: any) {
  if (!row) return;
  if (props.multiple) {
    toggleSelect(row, true);
  } else {
    selectedId.value = row.storageId;
  }
}

/** 单选模式下点击行任意位置即选中（与 current-change 双保险，重复设置无害） */
function handleRowClick(row: any) {
  if (!props.multiple && row) {
    selectedId.value = row.storageId;
  }
}

function handleRowDblClick(row: any) {
  // 只允许选具体用户（现在永远是 user:id）
  if (props.multiple) {
    toggleSelect(row, true);
  } else {
    selectedId.value = row.storageId;
    emit("confirm", row.storageId, { handlerName: row.handlerName, handlerId: row.handlerId });
    visible.value = false;
  }
}

function toggleSelect(row: HandlerRow, checked: boolean) {
  if (!row) return;
  if (checked) {
    selectedMap.set(row.storageId, row);
  } else {
    selectedMap.delete(row.storageId);
  }
}

function handleConfirm() {
  if (props.multiple) {
    const items = Array.from(selectedMap.values()).map((r) => ({
      storageId: r.storageId,
      handlerId: r.handlerId,
      handlerName: r.handlerName,
      handlerType: "user" as const,
    }));
    if (items.length === 0) return;
    if (items.length === 1) {
      emit("confirm", items[0].storageId, { handlerName: items[0].handlerName, handlerId: items[0].handlerId });
    }
    emit("confirmMultiple", items);
  } else {
    if (!selectedId.value) return;
    const row = tableData.value.find((r) => r.storageId === selectedId.value);
    const extra = row ? { handlerName: row.handlerName, handlerId: row.handlerId } : undefined;
    emit("confirm", selectedId.value, extra);
  }
  visible.value = false;
}
</script>

<style scoped lang="scss">
.user-picker-body {
  min-height: 200px;
}

.filter-bar {
  margin-bottom: 8px;
  padding: 4px 2px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  :deep(.el-form-item) {
    margin-bottom: 0;
  }
}

.pick-hint-bar {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  font-size: 12px;
  color: #909399;
  background: var(--el-bg-color-page);
  border: 1px dashed var(--el-border-color-lighter);
  border-radius: 4px;
  margin-bottom: 10px;
}

.table-footer {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
}

.handler-name {
  font-weight: 500;
  color: var(--el-text-color-primary);
}

.selected-summary {
  margin-top: 12px;
  padding: 8px 12px;
  background: var(--el-bg-color-page);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
  line-height: 28px;
}

.mr-6 {
  margin-right: 6px;
}
.more-hint {
  margin-left: 4px;
  color: var(--el-text-color-secondary);
}
:deep(.hide-label .el-radio__label) {
  display: none;
}
</style>
