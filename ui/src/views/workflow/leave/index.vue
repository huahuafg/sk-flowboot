<template>
  <div class="page-container">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span class="card-header__title">我的请假单</span>
          <el-button type="primary" @click="handleNew">
            <el-icon><Plus /></el-icon> 新建请假申请
          </el-button>
        </div>
      </template>

      <el-table v-loading="loading" :data="leaves" border style="width: 100%">
        <el-table-column type="index" label="#" width="55" align="center" />
        <el-table-column label="事项标题" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <el-link
              v-if="row.flowInstanceId"
              type="primary"
              underline="hover"
              class="font-medium"
              @click="handleView(row)"
            >
              {{ formatLeaveTitle(row) }}
            </el-link>
            <span v-else class="font-medium">{{ formatLeaveTitle(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" type="info" effect="plain">
              {{ leaveTypeMap[row.leaveType] || row.leaveType }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="请假时段" width="205">
          <template #default="{ row }">
            {{ row.startDate || "-" }} ~ {{ row.endDate || "-" }}
          </template>
        </el-table-column>
        <el-table-column prop="days" label="天数" width="70" align="center" />
        <el-table-column prop="reason" label="事由" min-width="180" show-overflow-tooltip />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="(getStatusInfo(row.status) as any).type" size="small">
              {{ getStatusInfo(row.status).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="申请时间" width="165">
          <template #default="{ row }">
            {{ fmtTime(row.createTime) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" align="center">
          <template #default="{ row }">
            <el-button
              v-if="row.flowInstanceId"
              type="primary"
              size="small"
              class="ta-btn"
              @click="handleView(row)"
            >
              查看流程
            </el-button>
            <el-button
              v-else
              type="success"
              size="small"
              class="ta-btn"
              @click="handleStartFlow(row)"
            >
              编辑
            </el-button>
            <el-button
              type="info"
              plain
              size="small"
              class="ta-btn"
              @click="handlePrint(row)"
            >
              打印
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <pagination
        v-model:page="pageNum"
        v-model:limit="pageSize"
        :total="total"
        @pagination="loadData"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { listMyLeaves, resolveFlowByMainTable } from "@/api/workflow";
import { PrintAPI } from "@/api/print";

const router = useRouter();
const loading = ref(false);
const leaves = ref<any[]>([]);
const total = ref(0);
const pageNum = ref(1);
const pageSize = ref(10);

/** 请假流程编码（按主表 biz_leave_request 绑定动态解析，避免硬编码流程编码） */
const leaveFlowCode = ref("");

/** 请假类型映射 */
const leaveTypeMap: Record<string, string> = {
  annual: "年假",
  personal: "事假",
  sick: "病假",
  marriage: "婚假",
  maternity: "产假",
  compensatory: "调休",
};

/** 业务状态映射 */
const statusOptions = [
  { value: 0, label: "草稿", type: "info" },
  { value: 1, label: "审批中", type: "warning" },
  { value: 2, label: "已通过", type: "success" },
  { value: 3, label: "已驳回", type: "danger" },
  { value: 4, label: "已撤销", type: "info" },
  { value: 5, label: "已终止", type: "danger" },
];

function getStatusInfo(status: number) {
  return statusOptions.find((s) => s.value === status) || { label: "未知", type: "info" };
}

function formatLeaveTitle(row: any): string {
  if (row?.title) return row.title;
  const name = row?.applicantName || row?.applicant || "";
  const typeLabel = leaveTypeMap[row?.leaveType] || row?.leaveType || "";
  const base = `${name}${typeLabel}请假单` || "请假单";
  const rawDate = row?.createTime || row?.startDate;
  if (rawDate) {
    const d = new Date(rawDate);
    if (!isNaN(d.getTime())) {
      const pad = (n: number) => (n < 10 ? "0" + n : String(n));
      return `${base}-${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}`;
    }
    const compact = String(rawDate).replace(/[^0-9]/g, "").slice(0, 8);
    if (compact.length === 8) return `${base}-${compact}`;
  }
  return base;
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

onMounted(async () => {
  await loadData();
  resolveLeaveFlowCode();
});

/** 按主表绑定解析请假流程编码（一表多流程且未配 biz_type 时后端会提示异常） */
async function resolveLeaveFlowCode() {
  try {
    const code = (await resolveFlowByMainTable("biz_leave_request")) as any;
    if (code) leaveFlowCode.value = String(code);
  } catch {
    // 解析失败时发起操作会给出明确提示
  }
}

async function loadData() {
  loading.value = true;
  try {
    const res = await listMyLeaves(pageNum.value, pageSize.value);
    const data = res as any;
    if (data?.records) {
      leaves.value = data.records;
      total.value = Number(data.total) || 0;
    } else if (Array.isArray(data)) {
      leaves.value = data;
      total.value = data.length;
    } else {
      leaves.value = [];
      total.value = 0;
    }
  } catch {
    ElMessage.error("加载请假列表失败");
  } finally {
    loading.value = false;
  }
}

function handlePageChange(page: number) {
  pageNum.value = page;
  loadData();
}

function handleSizeChange(size: number) {
  pageSize.value = size;
  pageNum.value = 1;
  loadData();
}

/** 查看详情（跳转详情页 = 审批详情，不可编辑由详情页终态控制）*/
function handleView(row: any) {
  if (row.flowInstanceId) {
    router.push(`/workflow/detail/${String(row.flowInstanceId)}`);
  } else {
    ElMessage.info("该请假单尚未发起流程");
  }
}

/** 编辑表单（未发起/已被管理员重置的单据：打开表单预填，提交后重新发起流程） */
function handleStartFlow(row: any) {
  if (!leaveFlowCode.value) {
    ElMessage.warning("未能自动定位请假流程，请联系管理员检查流程与业务表的绑定配置");
    return;
  }
  router.push({ path: "/workflow/start", query: { flowCode: leaveFlowCode.value, leaveId: String(row.id) } });
}

/** 新建请假申请 */
function handleNew() {
  if (!leaveFlowCode.value) {
    ElMessage.warning("未能自动定位请假流程，请联系管理员检查流程与业务表的绑定配置");
    return;
  }
  router.push({ path: "/workflow/start", query: { flowCode: leaveFlowCode.value } });
}

/** 打印请假审批单（调用统一打印引擎 LEAVE_FORM_A4 模板） */
async function handlePrint(row: any) {
  if (!row?.id) return;
  const res = await PrintAPI.previewBlob({
    templateCode: "LEAVE_FORM_A4",
    bizType: "leave",
    bizId: row.id,
    outputFormat: "pdf",
  });
  const contentType = String(res.headers?.["content-type"] || "application/pdf");
  const blob = new Blob([res.data], { type: contentType });
  const url = window.URL.createObjectURL(blob);
  window.open(url, "_blank");
  setTimeout(() => window.URL.revokeObjectURL(url), 60000);
}
</script>

<style scoped lang="scss">
.page-container {
  height: 100%;
  padding: 16px;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;

  &__title {
    font-size: 16px;
    font-weight: 600;
  }
}

.pagination-wrapper {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
