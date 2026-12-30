<template>
  <div class="page-container">
    <!-- 初始加载中，不渲染任何内容避免闪烁 -->
    <div v-if="pageLoading" class="page-loading">
      <el-icon class="is-loading" :size="32"><Loading /></el-icon>
    </div>

    <template v-else>
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span class="card-header__title">{{ directForm ? `新建${startBizMeta?.title || '申请'}` : '发起流程' }}</span>
          <el-button v-if="!directForm" text type="primary" @click="loadDefinitions">
            <el-icon><Refresh /></el-icon> 刷新
          </el-button>
        </div>
      </template>

      <!-- 步骤条（仅在非直达模式显示） -->
      <el-steps v-if="!directForm" :active="selectedDef ? 1 : 0" finish-status="success" class="mb-20">
        <el-step title="选择流程" description="选择要发起的流程定义" />
        <el-step title="填写表单" description="填写业务表单信息" />
      </el-steps>

      <!-- 步骤1：选择流程定义（仅在非直达模式且未选择时显示） -->
      <div v-if="!selectedDef && !directForm" class="step-content">
        <el-empty v-if="!defLoading && definitions.length === 0" description="暂无已发布的流程定义，请先在流程设计器中创建并发布">
          <el-button type="primary" @click="loadDefinitions">刷新</el-button>
        </el-empty>
        <el-row v-else :gutter="16">
          <el-col v-for="def in definitions" :key="def.id" :span="8" class="mb-12">
            <el-card shadow="hover" class="def-card" @click="handleDefSelect(def)">
              <div class="def-card__header">
                <span class="def-card__name">{{ def.flowName }}</span>
                <el-tag size="small" :type="def.isPublish === 1 ? 'success' : 'info'">
                  v{{ def.version }}
                </el-tag>
              </div>
              <div class="def-card__body">
                <div class="def-card__row">
                  <span class="def-card__label">编码：</span>
                  <span>{{ def.flowCode }}</span>
                </div>
                <div v-if="def.category" class="def-card__row">
                  <span class="def-card__label">类别：</span>
                  <span>{{ def.category }}</span>
                </div>
              </div>
              <div class="def-card__footer">
                <el-button type="primary" size="small" @click.stop="handleDefSelect(def)">
                  发起
                </el-button>
              </div>
            </el-card>
          </el-col>
        </el-row>
      </div>

      <!-- 步骤2：填写表单（使用 v-show 防止表单意外销毁） -->
      <div v-show="selectedDef || directForm" class="step-content">
        <!-- 权限错误提示 -->
        <el-result v-if="permissionError" icon="warning" :title="permissionError" class="permission-error">
          <template #extra>
            <el-button type="primary" @click="router.push('/workflow/leave')">返回列表</el-button>
          </template>
        </el-result>

        <template v-else>
        <div v-if="!directForm" class="form-header">
          <el-button text @click="selectedDef = null">
            <el-icon><ArrowLeft /></el-icon> 重新选择
          </el-button>
        </div>

        <el-divider />

        <!-- 请假表单（对接 biz_leave_request 业务表） -->
        <el-form v-if="formType === 'leave'" :model="leaveForm" label-width="100px" class="flow-form" @submit.prevent>
          <el-form-item label="请假类型" required>
            <el-select v-model="leaveForm.leaveType" placeholder="请选择" style="width: 100%">
              <el-option v-for="item in leaveTypes" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="请假日期" required>
            <el-date-picker
              v-model="leaveForm.dateRange"
              type="daterange"
              range-separator="至"
              start-placeholder="开始日期"
              end-placeholder="结束日期"
              value-format="YYYY-MM-DD"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="请假天数">
            <el-input-number v-model="leaveForm.days" :min="0.5" :step="0.5" :precision="1" :value-on-clear="0.5" />
            <span class="ml-8 text-gray-400">天</span>
          </el-form-item>
          <el-form-item label="请假事由" required>
            <el-input v-model="leaveForm.reason" type="textarea" :rows="4" placeholder="请详细描述请假原因" />
          </el-form-item>
          <el-form-item label="证明附件">
            <div v-if="prefilledLeaveId" class="w-full">
              <BizAttachment biz-type="leave" :biz-id="prefilledLeaveId" />
            </div>
            <div v-else class="w-full">
              <div class="mb-2 flex items-center gap-2">
                <el-upload
                  :show-file-list="false"
                  :http-request="handlePendingAttachmentUpload"
                  multiple
                >
                  <el-button size="small" type="primary" plain :loading="uploadingAttach">
                    上传附件{{ uploadingAttach ? ` (${attachProgress}%)` : "" }}
                  </el-button>
                </el-upload>
                <span class="text-xs text-gray-400">支持病假条、调休证明等（分片续传与秒传）</span>
              </div>
              <div v-if="pendingAttachments.length > 0" class="space-y-1">
                <div
                  v-for="(att, idx) in pendingAttachments"
                  :key="String(att.fileGroupId)"
                  class="flex items-center justify-between rounded border border-gray-200 px-2 py-1 text-xs"
                >
                  <span class="truncate">{{ att.originalName }}</span>
                  <el-button link type="danger" size="small" @click="pendingAttachments.splice(idx, 1)">
                    移除
                  </el-button>
                </div>
              </div>
            </div>
          </el-form-item>
          <el-alert type="info" :closable="false" class="mt-12">
            <template #title>
              提交后将创建请假单并发起请假审批流程，审批通过后自动更新状态。
            </template>
          </el-alert>

          <!-- 下一步流程预览（选择天数后自动加载） -->
          <el-divider v-if="leaveForm.days > 0" />
          <template v-if="leaveForm.days > 0">
            <el-form-item v-if="previewLoading" label="下一步流程">
              <el-input disabled :model-value="'加载中...'" />
            </el-form-item>
            <el-form-item v-else-if="previewError" label="下一步流程">
              <el-input disabled :model-value="previewError" />
            </el-form-item>
            <template v-else-if="nextNodes.length > 0">
              <div v-for="(node, idx) in nextNodes" :key="idx">
                <el-form-item label="下一步流程">
                  <el-input disabled :model-value="node.nodeName" />
                </el-form-item>
                <el-form-item label="下一步处理人">
                  <el-input
                    v-if="node.handlers && node.handlers.filter((h: any) => h.name).length > 0"
                    disabled
                    :model-value="node.handlers.map((h: any) => h.name).filter(Boolean).join('、')"
                  />
                  <el-input v-else disabled :model-value="'未配置处理人'" />
                </el-form-item>
              </div>
            </template>
          </template>
        </el-form>

        <!-- 通用表单 -->
        <el-form v-else :model="genericForm" label-width="100px" class="flow-form" @submit.prevent>
          <el-form-item label="标题" required>
            <el-input v-model="genericForm.title" placeholder="请输入标题" />
          </el-form-item>
          <el-form-item label="详细内容">
            <el-input v-model="genericForm.content" type="textarea" :rows="6" placeholder="请输入详细内容" />
          </el-form-item>
        </el-form>

        <el-divider />

        <div class="form-actions">
          <el-button @click="handleCancel">取消</el-button>
          <el-button type="primary" :loading="loading" @click="handleSubmit">
            提交申请
          </el-button>
        </div>
        </template>
      </div>
    </el-card>
    </template>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, type UploadRequestOptions } from "element-plus";
import { Loading } from "@element-plus/icons-vue";
import BizAttachment from "@/components/BizAttachment/index.vue";
import { BizAttachmentAPI, uploadFileWithChunks, type FileVersionVO } from "@/api/file";
import {
  startFlow,
  listAuthorizedDefinitions,
  startLeaveFlow,
  getLeaveDetail,
  previewNextNodes,
  checkStartPermission,
} from "@/api/workflow";
import { getBizCardMetaByFlowCode, type BizCardMeta } from "../detail/bizCardRegistry";

/** 流程定义列表 */
const definitions = ref<any[]>([]);
const defLoading = ref(false);

/** 选中的流程定义 */
const selectedDef = ref<any>(null);

/** 请假表单 */
const leaveForm = reactive({
  leaveType: "",
  dateRange: [] as string[],
  reason: "",
  days: 0,
});

/** 通用表单 */
const genericForm = reactive({
  title: "",
  content: "",
});

/** 预填的请假单ID（草稿发起时回填，提交时更新原单据而非重复新建） */
const prefilledLeaveId = ref("");

/** 新建请假单尚未生成 ID 前暂存的已上传附件 */
const pendingAttachments = ref<FileVersionVO[]>([]);
const uploadingAttach = ref(false);
const attachProgress = ref(0);

/** 是否通过 flowCode 直达表单（跳过流程选择步骤） */
const directForm = ref(false);

/** 权限错误提示 */
const permissionError = ref("");

/** 页面加载中（初始权限检查完成前不渲染内容） */
const pageLoading = ref(true);

const loading = ref(false);

const route = useRoute();
const router = useRouter();

/** 假期类型选项 */
const leaveTypes = [
  { label: "年假", value: "annual" },
  { label: "事假", value: "personal" },
  { label: "病假", value: "sick" },
  { label: "婚假", value: "marriage" },
  { label: "产假", value: "maternity" },
  { label: "调休", value: "compensatory" },
];

/** 当前表单类型：按主表绑定从业务卡片注册表动态解析（一表多流程兼容），缺省通用表单 */
const formType = ref<"" | "leave" | "generic">("");

/** 当前流程的业务卡片元信息（含发起表单类型、提交后跳转路由等） */
const startBizMeta = ref<BizCardMeta | null>(null);

/** 选中流程定义后动态解析业务表单类型 */
watch(selectedDef, async (def) => {
  startBizMeta.value = null;
  formType.value = "";
  if (!def?.flowCode) return;
  const meta = await getBizCardMetaByFlowCode(def.flowCode);
  startBizMeta.value = meta;
  formType.value = (meta?.startFormKind as any) || "generic";
});

onMounted(async () => {
  const flowCode = route.query.flowCode as string;
  const leaveId = route.query.leaveId as string;

  // 直达表单：先检查权限，无权限直接拦截，不加载任何流程内容
  if (flowCode) {
    directForm.value = true;
    try {
      const res = (await checkStartPermission(flowCode)) as any;
      const hasPerm = typeof res === 'boolean' ? res : res.hasPermission;
      if (hasPerm === false) {
        const flowName = typeof res === 'boolean' ? flowCode : (res.flowName || flowCode);
        permissionError.value = `您没有权限发起「${flowName}」流程，请联系管理员`;
        pageLoading.value = false;
        return; // 直接返回，不再加载任何内容
      }
    } catch {
      // 接口异常，继续加载流程列表
    }
  }

  // 有权限或无直达参数，加载流程定义
  await loadDefinitions();

  if (flowCode) {
    const def = definitions.value.find((d) => d.flowCode === flowCode);
    if (def) {
      selectedDef.value = def;
    } else {
      ElMessage.warning(`未找到编码为「${flowCode}」的已发布流程定义，请先在流程设计器中创建并发布`);
    }
  }

  // 预填已有请假单（草稿发起：?leaveId=xxx）
  if (leaveId) {
    prefilledLeaveId.value = leaveId;
    try {
      const detail = (await getLeaveDetail(leaveId)) as any;
      if (detail?.id) {
        leaveForm.leaveType = detail.leaveType || "";
        leaveForm.dateRange = [detail.startDate, detail.endDate].filter(Boolean);
        leaveForm.days = detail.days || 0;
        leaveForm.reason = detail.reason || "";
      }
    } catch {
      // 预填失败不影响正常发起
    }
  }

  pageLoading.value = false;
});

async function loadDefinitions() {
  defLoading.value = true;
  try {
    const res = await listAuthorizedDefinitions();
    definitions.value = (res as any) || [];
  } catch {
    definitions.value = [];
  } finally {
    defLoading.value = false;
  }
}

function handleDefSelect(def: any) {
  selectedDef.value = def;
}

/** 提交发起流程 */
async function handleSubmit() {
  if (!selectedDef.value) {
    ElMessage.warning("请先选择流程定义");
    return;
  }

  if (formType.value === "leave") {
    // 表单校验
    if (!leaveForm.leaveType) {
      ElMessage.warning("请选择请假类型");
      return;
    }
    if (!leaveForm.dateRange || leaveForm.dateRange.length < 2) {
      ElMessage.warning("请选择请假日期");
      return;
    }
    if (!leaveForm.reason) {
      ElMessage.warning("请填写请假事由");
      return;
    }
    // 预览校验：有错误时不允许提交
    if (previewError.value) {
      ElMessage.warning(previewError.value);
      return;
    }
    // 没有预览数据时先加载一次
    if (nextNodes.value.length === 0) {
      await loadPreview();
      if (previewError.value || nextNodes.value.length === 0) {
        ElMessage.warning(previewError.value || "无法获取下一步节点信息，请检查请假天数");
        return;
      }
    }
    // 检查每个节点是否已选择处理人
    for (const node of nextNodes.value) {
      if (node.handlers && node.handlers.length > 1 && !selectedHandlers.value[node.nodeCode]) {
        ElMessage.warning(`请为「${node.nodeName}」选择处理人`);
        return;
      }
    }
  }

  loading.value = true;
  try {
    if (formType.value === "leave") {
      await handleLeaveSubmit();
    } else {
      await handleGenericSubmit();
    }
    ElMessage.success("流程发起成功");
    // 直达表单模式：按注册表配置跳转业务列表页；非直达模式重置表单
    if (directForm.value) {
      if (startBizMeta.value?.startRedirect) {
        router.push(startBizMeta.value.startRedirect);
      } else {
        resetForm();
      }
    } else {
      resetForm();
    }
  } catch {
    ElMessage.error("流程发起失败");
  } finally {
    loading.value = false;
  }
}

/** 暂存附件分片上传 */
async function handlePendingAttachmentUpload(options: UploadRequestOptions) {
  uploadingAttach.value = true;
  attachProgress.value = 0;
  try {
    const ver = await uploadFileWithChunks(options.file, {
      onProgress: (p) => (attachProgress.value = p),
    });
    pendingAttachments.value.push(ver);
    ElMessage.success(`「${ver.originalName}」已上传，提交申请后自动关联`);
  } finally {
    uploadingAttach.value = false;
  }
}

/** 发起请假流程（对接真实业务表，并自动绑定暂存附件） */
async function handleLeaveSubmit() {
  // 调用请假业务接口，后端会自动创建/更新业务记录 + 发起流程 + 回写关联
  const saved = (await startLeaveFlow({
    id: prefilledLeaveId.value || undefined,
    leaveType: leaveForm.leaveType,
    startDate: leaveForm.dateRange[0],
    endDate: leaveForm.dateRange[1],
    days: leaveForm.days || calcDays(leaveForm.dateRange),
    reason: leaveForm.reason,
    nextHandler: Object.values(selectedHandlers.value).filter(Boolean).join(","),
  })) as any;

  const leaveId = saved?.id || prefilledLeaveId.value;
  if (leaveId && pendingAttachments.value.length > 0) {
    await BizAttachmentAPI.bind({
      bizType: "leave",
      bizId: leaveId,
      slotKey: "default",
      fileGroupIds: pendingAttachments.value.map((a) => a.fileGroupId),
    });
  }
}

/** 计算请假天数 */
function calcDays(dateRange: string[]): number {
  if (!dateRange || dateRange.length < 2) return 0;
  const start = new Date(dateRange[0]).getTime();
  const end = new Date(dateRange[1]).getTime();
  return Math.max(1, Math.ceil((end - start) / (1000 * 60 * 60 * 24)) + 1);
}

/** 选择日期范围时自动计算天数 */
watch(() => leaveForm.dateRange, ([start, end]) => {
  if (start && end) {
    leaveForm.days = calcDays([start, end]);
  }
});

/* ---------- 下一步节点预览 ---------- */
const nextNodes = ref<any[]>([]);
const previewLoading = ref(false);
const previewError = ref("");
const selectedHandlers = ref<Record<string, string>>({});

/** 根据请假天数预览下一步节点 */
async function loadPreview() {
  if (!leaveForm.days || leaveForm.days <= 0) {
    nextNodes.value = [];
    previewError.value = "";
    return;
  }
  previewLoading.value = true;
  previewError.value = "";
  selectedHandlers.value = {};
  try {
    const res = await previewNextNodes({
      flowCode: selectedDef.value?.flowCode || "",
      variables: { days: leaveForm.days },
    });
    const data = (res as any) || [];
    nextNodes.value = data;
    // 检查是否有下一步审批节点
    const nodes = data.filter((n: any) => n.nodeType === 1);
    if (nodes.length === 0) {
      previewError.value = "未找到下一步审批节点，可能流程配置有误";
    } else {
      // 检查每个节点是否有处理人，默认选中第一个
      const noHandler = nodes.filter((n: any) => !n.handlers || n.handlers.length === 0);
      if (noHandler.length > 0) {
        const names = noHandler.map((n: any) => n.nodeName).join("、");
        previewError.value = `节点「${names}」未配置处理人，请联系管理员`;
      } else {
        // 每个节点默认选中第一个处理人
        for (const node of nodes) {
          if (node.handlers && node.handlers.length > 0) {
            selectedHandlers.value[node.nodeCode] = node.handlers[0].id;
          }
        }
      }
    }
  } catch {
    nextNodes.value = [];
    previewError.value = "预览下一步节点失败";
  } finally {
    previewLoading.value = false;
  }
}

/** 监听天数变化自动预览下一步 */
watch(() => leaveForm.days, () => {
  loadPreview();
});

/** 发起通用流程 */
async function handleGenericSubmit() {
  if (!genericForm.title) {
    ElMessage.warning("请填写标题");
    return;
  }

  const variables: Record<string, any> = {
    title: genericForm.title,
    content: genericForm.content,
  };

  await startFlow({
    flowCode: selectedDef.value.flowCode,
    businessId: `GENERIC-${Date.now()}`,
    handler: "",
    variables,
    message: "发起流程",
  });
}

function resetForm() {
  selectedDef.value = null;
  directForm.value = false;
  prefilledLeaveId.value = "";
  pendingAttachments.value = [];
  permissionError.value = "";
  leaveForm.leaveType = "";
  leaveForm.dateRange = [];
  leaveForm.reason = "";
  leaveForm.days = 0;
  genericForm.title = "";
  genericForm.content = "";
}

/** 取消：直达表单模式（发起/编辑）直接返回对应业务列表页；非直达模式仅回到流程选择 */
function handleCancel() {
  if (directForm.value && startBizMeta.value?.startRedirect) {
    router.push(startBizMeta.value.startRedirect);
    return;
  }
  resetForm();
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

.mb-20 {
  margin-bottom: 20px;
}

.mb-12 {
  margin-bottom: 12px;
}

.ml-8 {
  margin-left: 8px;
}

.mt-12 {
  margin-top: 12px;
}

.step-content {
  margin-top: 20px;
}

.def-card {
  cursor: pointer;
  transition: all 0.2s;
  height: 100%;

  &:hover {
    transform: translateY(-2px);
  }

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 12px;
  }

  &__name {
    font-size: 15px;
    font-weight: 600;
    color: #303133;
  }

  &__body {
    margin-bottom: 12px;
  }

  &__row {
    font-size: 13px;
    color: #606266;
    margin-bottom: 4px;
  }

  &__label {
    color: #909399;
  }

  &__footer {
    text-align: right;
  }
}

.form-header {
  display: flex;
  align-items: center;
  gap: 12px;
}

.flow-form {
  max-width: 600px;
  margin: 0 auto;
}

.form-actions {
  text-align: center;
  padding: 16px 0;
}

.text-gray-400 {
  color: #909399;
}

/* ---------- 下一步流程预览 ---------- */
/* 使用 el-form-item 自动对齐，无需额外样式 */

.permission-error {
  padding: 48px 0;
  :deep(.el-result__title) {
    font-size: 16px;
    color: var(--el-text-color-regular);
  }
}

.page-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 300px;
}
</style>
