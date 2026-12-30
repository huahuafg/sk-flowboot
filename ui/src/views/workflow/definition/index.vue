<template>
  <div class="page-container">
    <!-- 搜索栏 -->
    <el-card class="page-search" shadow="never">
      <el-form :model="{ keyword }" :inline="true">
        <el-form-item label="搜索">
          <el-input v-model="keyword" placeholder="流程名称 / 编码" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">搜索</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 列表内容 -->
    <el-card class="page-content" :class="{ 'page-content--empty': !definitions.length }" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <span class="page-title">流程定义管理</span>
          <el-badge :value="definitions.length" :max="999" class="ml-8" />
        </div>
        <div class="page-toolbar__right">
          <el-button class="page-icon-btn" @click="loadData">
            <el-icon><Refresh /></el-icon>
          </el-button>
          <el-button type="primary" @click="handleCreate">
            <el-icon><Plus /></el-icon> 新建流程
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <el-table v-loading="loading" :data="pagedDefinitions" max-height="100%" border class="page-table">
        <el-table-column prop="flowName" label="流程名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="flowCode" label="流程编码" min-width="130" show-overflow-tooltip />
        <el-table-column prop="version" label="版本" width="80" align="center" />
        <el-table-column label="设计器模型" width="120" align="center">
          <template #default="{ row }">
            <el-tag :type="row.modelValue === 'CLASSICS' ? 'success' : 'info'" effect="light" round size="small">
              {{ getModelLabel(row.modelValue) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发布状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="getPublishTag(row.isPublish).type" size="small">
              {{ getPublishTag(row.isPublish).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="激活状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="getActiveTag(row.activityStatus).type" size="small">
              {{ getActiveTag(row.activityStatus).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="category" label="类别" width="100" show-overflow-tooltip />
        <el-table-column prop="updateTime" label="更新时间" width="170" />
        <el-table-column label="操作" width="470" fixed="right" align="center">
          <template #default="{ row }">
            <el-button type="primary" size="small" class="ta-btn" @click="handleEdit(row)">编辑</el-button>
            <el-button type="success" size="small" class="ta-btn" @click="handlePreview(row)">预览</el-button>
            <el-button v-if="row.isPublish !== 1" type="warning" size="small" class="ta-btn" @click="handlePublish(row)">发布</el-button>
            <el-button v-else type="info" size="small" class="ta-btn" @click="handleUnPublish(row)">取消发布</el-button>
            <el-button v-if="row.activityStatus === 1" type="info" size="small" class="ta-btn" @click="handleInactive(row)">挂起</el-button>
            <el-button v-else type="success" size="small" class="ta-btn" @click="handleActive(row)">激活</el-button>
            <el-button size="small" class="ta-btn" @click="handleCopy(row)">复制</el-button>
            <el-button size="small" class="ta-btn" @click="handleExport(row)">导出</el-button>
            <el-button type="danger" size="small" class="ta-btn" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      </div>

      <pagination
        v-model:page="pageNum"
        v-model:limit="pageSize"
        :total="definitions.length"
        class="page-pagination"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  listDefAll,
  publishDef,
  unPublishDef,
  activeDef,
  inactiveDef,
  copyDef,
  removeDef,
  exportDefJson,
  countRunningDefInstances,
} from "@/api/workflow";

const router = useRouter();
const loading = ref(false);
const definitions = ref<any[]>([]);
const keyword = ref("");
const pageNum = ref(1);
const pageSize = ref(10);

const pagedDefinitions = computed(() => {
  const start = (pageNum.value - 1) * pageSize.value;
  return definitions.value.slice(start, start + pageSize.value);
});

/** 发布状态映射 */
function getPublishTag(isPublish: number) {
  switch (isPublish) {
    case 1: return { label: "已发布", type: "success" as const };
    case 9: return { label: "已失效", type: "info" as const };
    default: return { label: "未发布", type: "warning" as const };
  }
}

/** 激活状态映射 */
function getActiveTag(activityStatus: number) {
  return activityStatus === 1
    ? { label: "激活", type: "success" as const }
    : { label: "挂起", type: "info" as const };
}

/** 设计器模型 */
function getModelLabel(modelValue: string) {
  return modelValue === "CLASSICS" ? "经典模式" : "仿钉钉模式";
}

onMounted(async () => {
  await loadData();
});

async function loadData() {
  loading.value = true;
  try {
    const res = await listDefAll(keyword.value || undefined);
    definitions.value = (res as any) || [];
  } catch (e: any) {
    if (!e?._handled) {
      ElMessage.error(e?.message || "加载流程定义列表失败");
    }
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  pageNum.value = 1;
  loadData();
}

function handleReset() {
  keyword.value = "";
  pageNum.value = 1;
  loadData();
}

/** 新建流程（跳转设计器） */
function handleCreate() {
  router.push("/workflow/designer");
}

/** 编辑流程（跳转设计器） */
async function handleEdit(row: any) {
  try {
    const running = (await countRunningDefInstances(row.id)) as unknown as number;
    if (running > 0) {
      try {
        await ElMessageBox.confirm(
          `当前流程有 ${running} 个实例正在运行。\n修改后保存将发布为新版本，运行中的实例继续按旧版本流转，新发起的流程使用新版本。\n\n是否继续编辑？`,
          "提示",
          { type: "warning", confirmButtonText: "继续编辑", cancelButtonText: "取消" }
        );
      } catch {
        return;
      }
    }
  } catch {
    // 查询失败也允许进入编辑，不阻塞
  }
  router.push(`/workflow/designer?id=${row.id}`);
}

/** 预览流程 */
function handlePreview(row: any) {
  router.push(`/workflow/designer?id=${row.id}&mode=preview`);
}

/** 发布 */
async function handlePublish(row: any) {
  await ElMessageBox.confirm(`确定发布流程「${row.flowName}」？发布后用户可发起该流程。`, "提示", { type: "info" });
  await publishDef(row.id);
  ElMessage.success("发布成功");
  await loadData();
}

/** 取消发布 */
async function handleUnPublish(row: any) {
  try {
    const running = (await countRunningDefInstances(row.id)) as unknown as number;
    if (running > 0) {
      ElMessage.warning(`当前流程有 ${running} 个实例正在运行，无法取消发布。请等待所有流程结束后再操作。`);
      return;
    }
  } catch {
    // 查询失败也继续，后端会做二次检查
  }
  await ElMessageBox.confirm(`确定取消发布流程「${row.flowName}」？取消后用户无法发起新流程，运行中的实例不受影响。`, "提示", { type: "warning" });
  await unPublishDef(row.id);
  ElMessage.success("已取消发布");
  await loadData();
}

/** 激活 */
async function handleActive(row: any) {
  await activeDef(row.id);
  ElMessage.success("已激活");
  await loadData();
}

/** 挂起 */
async function handleInactive(row: any) {
  await ElMessageBox.confirm(`确定挂起流程「${row.flowName}」？挂起后不可发起新流程，运行中的实例不受影响。`, "提示", { type: "warning" });
  await inactiveDef(row.id);
  ElMessage.success("已挂起");
  await loadData();
}

/** 复制 */
async function handleCopy(row: any) {
  await copyDef(row.id);
  ElMessage.success("复制成功");
  await loadData();
}

/** 删除 */
async function handleDelete(row: any) {
  try {
    const running = (await countRunningDefInstances(row.id)) as unknown as number;
    if (running > 0) {
      ElMessage.warning(`当前流程有 ${running} 个实例正在运行，无法删除。请等待所有流程结束后再操作。`);
      return;
    }
  } catch {
    // 查询失败也继续，后端会做二次检查
  }
  await ElMessageBox.confirm(`确定删除流程「${row.flowName}」？删除后不可恢复。`, "警告", {
    type: "warning",
    confirmButtonText: "确定删除",
    confirmButtonClass: "el-button--danger",
  });
  await removeDef(row.id);
  ElMessage.success("已删除");
  await loadData();
}

/** 导出JSON */
async function handleExport(row: any) {
  try {
    const res = await exportDefJson(row.id);
    const jsonStr = typeof res === "string" ? res : JSON.stringify(res, null, 2);
    const blob = new Blob([jsonStr], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `${row.flowName || "flow"}-v${row.version}.json`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
    ElMessage.success("导出成功");
  } catch {
    ElMessage.error("导出失败");
  }
}
</script>

<style scoped lang="scss">
.page-container {
  height: 100%;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px;
}

.page-search {
  flex: 0 0 auto;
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

  &__right {
    display: flex;
    align-items: center;
    gap: 8px;
  }
}

.page-title {
  font-size: 16px;
  font-weight: 600;
  color: #303133;
}

.ml-8 {
  margin-left: 8px;
}
</style>
