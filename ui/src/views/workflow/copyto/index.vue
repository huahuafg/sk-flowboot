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
            placeholder="事项标题 / 发起人 / 抄送节点"
            clearable
            style="width: 240px"
          />
        </el-form-item>
        <el-form-item>
          <el-button @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card class="page-content" :class="{ 'page-content--empty': !filteredList.length }" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <span class="page-title">抄送给我的</span>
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
          @row-click="goDetail"
        >
        <el-table-column type="index" label="#" width="55" align="center" />
        <el-table-column label="事项标题" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">
            <router-link
              :to="`/workflow/detail/${String(row.instanceId)}`"
              class="flow-name-link biz-title-main"
              @click.stop
            >
              {{ row.bizTitle || row.flowName || "-" }}
            </router-link>
          </template>
        </el-table-column>
        <el-table-column label="流程类型" width="135" show-overflow-tooltip>
          <template #default="{ row }">
            <el-tag size="small" type="info" effect="plain">
              {{ row.flowName || row.flowCode || "-" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发起人" width="110" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.createByName || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="抄送节点" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.nodeName || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="收到时间" width="175">
          <template #default="{ row }">
            {{ fmtTime(row.createTime) }}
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
import { computed, onMounted, reactive, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { listCarbonCopyMe } from "@/api/workflow";

const router = useRouter();

const list = ref<any[]>([]);
const loading = ref(false);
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

const flowTypeOptions = computed(() =>
  Array.from(new Set(list.value.map((r) => r.flowName || r.flowCode).filter(Boolean)))
);

const filteredList = computed(() => {
  const kw = queryParams.keywords.trim().toLowerCase();
  const ft = queryParams.flowName.trim();
  return list.value.filter((row) => {
    const rowFlow = row.flowName || row.flowCode || "";
    if (ft && rowFlow !== ft) return false;
    if (!kw) return true;
    return [row.bizTitle, rowFlow, row.createByName, row.nodeName]
      .filter(Boolean)
      .some((v) => String(v).toLowerCase().includes(kw));
  });
});

const pagedList = computed(() => {
  const start = (pageNum.value - 1) * pageSize.value;
  return filteredList.value.slice(start, start + pageSize.value);
});

async function fetchData() {
  loading.value = true;
  try {
    const res = await listCarbonCopyMe();
    list.value = (res as any) || [];
  } catch {
    list.value = [];
  } finally {
    loading.value = false;
  }
}

onMounted(fetchData);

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

function goDetail(row: any) {
  if (row?.instanceId) router.push(`/workflow/detail/${String(row.instanceId)}`);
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
