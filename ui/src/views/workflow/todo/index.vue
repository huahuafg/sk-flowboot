<template>
  <div class="page-container">
    <el-card class="page-search" shadow="never">
      <el-form :model="queryParams" :inline="true">
        <el-form-item label="流程类型">
          <el-select
            v-model="queryParams.flowName"
            placeholder="全部流程"
            clearable
            style="width: 160px"
          >
            <el-option v-for="name in flowTypeOptions" :key="name" :label="name" :value="name" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="queryParams.keywords"
            placeholder="事项标题 / 发起人 / 当前节点"
            clearable
            style="width: 240px"
            @keyup.enter="handleQuery"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleQuery">搜索</el-button>
          <el-button @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card class="page-content" :class="{ 'page-content--empty': !filteredList.length }" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <span class="page-title">我的待办</span>
          <el-badge :value="filteredList.length" :max="99" class="ml-8" />
        </div>
        <div class="page-toolbar__right">
          <el-button class="page-icon-btn" @click="fetchData">
            <el-icon><Refresh /></el-icon>
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <el-table
          v-loading="loading"
          :data="pagedList"
          max-height="100%"
          border
          class="page-table"
          :row-style="{ cursor: 'pointer' }"
          @row-click="handleRowClick"
        >
        <el-table-column type="index" label="#" width="55" align="center" />
        <el-table-column label="事项标题" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">
            <router-link
              v-if="row.instanceId || row.instance_id"
              :to="`/workflow/detail/${String(row.instanceId || row.instance_id)}`"
              class="flow-name-link biz-title-main"
              @click.stop
            >
              {{ fmtBizTitle(row) }}
            </router-link>
            <span v-else class="biz-title-main">{{ fmtBizTitle(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="流程类型" width="135" show-overflow-tooltip>
          <template #default="{ row }">
            <el-tag size="small" type="info" effect="plain">
              {{ row.flowName || row.definitionName || "-" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="当前节点" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.nodeName || row.node_name || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="发起人" width="110" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.createByName || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="到达时间" width="175">
          <template #default="{ row }">
            {{ fmtTime(row.createTime || row.create_time) }}
          </template>
        </el-table-column>
        <el-table-column fixed="right" label="操作" width="80" align="center">
          <template #default="{ row }">
            <el-button type="primary" class="ta-btn" @click.stop="handleProcess(row)">
              办理
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      </div>

      <pagination
        v-model:page="pageNum"
        v-model:limit="pageSize"
        :total="filteredList.length"
        class="page-pagination"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onActivated, onMounted, reactive, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { listTodo } from "@/api/workflow";
import type { FlowTaskItem } from "@/api/workflow";
import { useTable } from "@/hooks/useTable";

const router = useRouter();

const queryParams = reactive({
  flowName: "",
  keywords: "",
});
const pageNum = ref(1);
const pageSize = ref(10);

watch(
  () => [queryParams.flowName, queryParams.keywords],
  () => {
    pageNum.value = 1;
  }
);

const { list, loading, fetchData } = useTable<FlowTaskItem>({
  apiFn: () => listTodo(),
  isPaginated: false,
  immediate: true,
});

const flowTypeOptions = computed(() =>
  Array.from(
    new Set(((list.value || []) as any[]).map((r) => r.flowName || r.definitionName).filter(Boolean))
  )
);

/** 默认按到达时间倒序排列（最新待办置顶），支持按流程类型与关键字筛选 */
const filteredList = computed(() => {
  const kw = queryParams.keywords.trim().toLowerCase();
  const ft = queryParams.flowName.trim();
  const sorted = [...(list.value || [])].sort((a: any, b: any) => {
    const ta = new Date(a.createTime || a.create_time || 0).getTime() || 0;
    const tb = new Date(b.createTime || b.create_time || 0).getTime() || 0;
    if (tb !== ta) return tb - ta;
    return String(b.id || "").localeCompare(String(a.id || ""));
  });
  return sorted.filter((row: any) => {
    const rowFlow = row.flowName || row.definitionName || "";
    if (ft && rowFlow !== ft) return false;
    if (!kw) return true;
    return [row.bizTitle, rowFlow, row.nodeName, row.createByName]
      .filter(Boolean)
      .some((v) => String(v).toLowerCase().includes(kw));
  });
});

const pagedList = computed(() => {
  const start = (pageNum.value - 1) * pageSize.value;
  return filteredList.value.slice(start, start + pageSize.value);
});

onMounted(() => {
  fetchData();
});

let activatedOnce = false;
onActivated(() => {
  if (activatedOnce) {
    fetchData();
  }
  activatedOnce = true;
});

function handleQuery() {
  fetchData();
}

function resetQuery() {
  queryParams.flowName = "";
  queryParams.keywords = "";
}

function fmtTime(t: any): string {
  if (!t) return "-";
  try {
    const d = new Date(t);
    if (isNaN(d.getTime())) return String(t);
    const pad = (n: number) => (n < 10 ? "0" + n : String(n));
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
  } catch {
    return String(t);
  }
}

/** 语义化事项标题（如「张三年假请假单-20261010」） */
function fmtBizTitle(row: any): string {
  return row.bizTitle || row.flowName || row.definitionName || "-";
}

function handleRowClick(row: any) {
  handleProcess(row);
}

function handleProcess(row: any) {
  const instanceId = row.instanceId || row.instance_id;
  if (instanceId) {
    router.push(`/workflow/detail/${String(instanceId)}`);
  }
}
</script>

<style scoped lang="scss">
.page-container {
  height: 100%;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ml-8 {
  margin-left: 8px;
}

.biz-title-main {
  font-weight: 600;
}

.flow-name-link {
  color: var(--el-color-primary);
  text-decoration: none;
  &:hover {
    text-decoration: underline;
  }
}
</style>
