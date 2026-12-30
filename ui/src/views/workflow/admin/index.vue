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
        <el-form-item label="流程状态">
          <el-select
            v-model="queryParams.flowStatusText"
            placeholder="全部状态"
            clearable
            style="width: 130px"
          >
            <el-option v-for="st in statusOptions" :key="st" :label="st" :value="st" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="queryParams.keywords"
            placeholder="事项标题 / 发起人 / 当前节点"
            clearable
            style="width: 240px"
          />
        </el-form-item>
        <el-form-item>
          <el-button @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card class="page-content" :class="{ 'page-content--empty': !filteredInstances.length }" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <span class="page-title">流程实例管理</span>
          <el-badge :value="filteredInstances.length" :max="999" class="ml-8" />
        </div>
        <div class="page-toolbar__right">
          <el-button class="page-icon-btn" @click="loadData">
            <el-icon><Refresh /></el-icon>
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <el-table
          v-loading="loading"
          :data="pagedInstances"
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
              :to="`/workflow/detail/${String(row.id)}`"
              class="flow-name-link biz-title-main"
              @click.stop
            >
              {{ row.bizTitle || row.flowName || "-" }}
            </router-link>
          </template>
        </el-table-column>
        <el-table-column label="流程类型" width="145" show-overflow-tooltip>
          <template #default="{ row }">
            <el-tag size="small" type="info" effect="plain">
              {{ fmtFlowName(row) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="nodeName" label="当前节点" min-width="140" show-overflow-tooltip />
        <el-table-column label="流程状态" width="95" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row)" size="small">
              {{ row.flowStatusText || row.flowStatus || "-" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="激活状态" width="85" align="center">
          <template #default="{ row }">
            <el-tag :type="Number(row.activityStatus) === 1 ? 'success' : 'info'" size="small">
              {{ row.activityStatusText || "-" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发起人" width="130" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.createByName || row.createBy || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">
            {{ fmtTime(row.createTime) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right" align="center">
          <template #default="{ row }">
            <el-button
              type="warning"
              size="small"
              class="ta-btn"
              @click.stop="handleReset(row)"
            >
              重置
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      </div>

      <pagination
        v-model:page="pageNum"
        v-model:limit="pageSize"
        :total="filteredInstances.length"
        class="page-pagination"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { listInstances, adminResetInstance } from "@/api/workflow";
import { formatFlowVersion } from "@/utils/format";

const router = useRouter();
const loading = ref(false);
const instances = ref<any[]>([]);

const queryParams = reactive({
  flowName: "",
  flowStatusText: "",
  keywords: "",
});
const pageNum = ref(1);
const pageSize = ref(10);

watch(
  () => [queryParams.flowName, queryParams.flowStatusText, queryParams.keywords],
  () => {
    pageNum.value = 1;
  }
);

const flowTypeOptions = computed(() =>
  Array.from(new Set(instances.value.map((r) => r.flowName).filter(Boolean)))
);

const statusOptions = computed(() =>
  Array.from(new Set(instances.value.map((r) => r.flowStatusText).filter(Boolean)))
);

const filteredInstances = computed(() => {
  const kw = queryParams.keywords.trim().toLowerCase();
  const ft = queryParams.flowName.trim();
  const st = queryParams.flowStatusText.trim();
  return instances.value.filter((row) => {
    if (ft && row.flowName !== ft) return false;
    if (st && row.flowStatusText !== st) return false;
    if (!kw) return true;
    return [row.bizTitle, row.flowName, row.nodeName, row.createByName, row.createBy]
      .filter(Boolean)
      .some((v) => String(v).toLowerCase().includes(kw));
  });
});

const pagedInstances = computed(() => {
  const start = (pageNum.value - 1) * pageSize.value;
  return filteredInstances.value.slice(start, start + pageSize.value);
});

onMounted(async () => {
  await loadData();
});

async function loadData() {
  loading.value = true;
  try {
    const res = await listInstances();
    instances.value = (res as any) || [];
  } catch {
    ElMessage.error("加载流程实例失败");
  } finally {
    loading.value = false;
  }
}

function resetQuery() {
  queryParams.flowName = "";
  queryParams.flowStatusText = "";
  queryParams.keywords = "";
}

async function handleReset(row: any) {
  try {
    await ElMessageBox.confirm(
      `重置后流程数据将删除，业务表单保留；表单上的实例ID、状态、审批结果将重置为初始值（未配置的字段自动跳过），用户可重新编辑提交。确定要重置「${row.bizTitle || fmtFlowName(row)}」吗？`,
      "提示",
      { type: "warning", confirmButtonText: "确定重置", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await adminResetInstance(row.id);
    ElMessage.success("已重置");
    await loadData();
  } catch {
    // 后端返回具体原因
  }
}

function fmtFlowName(row: any): string {
  const name = row.flowName || "-";
  const ver = formatFlowVersion(row.version);
  return ver ? `${name} ${ver}` : name;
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
  router.push(`/workflow/detail/${String(row.id)}`);
}

function statusTagType(row: any): "primary" | "success" | "info" {
  switch (String(row.flowStatus)) {
    case "0":
    case "1":
      return "primary";
    case "2":
    case "8":
      return "success";
    case "4":
    case "5":
    case "6":
    case "9":
    case "10":
      return "info";
    default:
      return "info";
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

.page-content {
  flex: 1;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.page-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;

  &__left {
    display: flex;
    align-items: center;
  }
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
