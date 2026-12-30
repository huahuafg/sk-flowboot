<template>
  <el-form :model="bizData" label-width="90px" class="flow-form">
    <el-row :gutter="24">
      <el-col :span="12">
        <el-form-item v-if="!isHidden(FIELD_KEY.applicantName)" label="申请人">
          <el-input
            :model-value="bizData.applicantName || bizData.applicant || '-'"
            :disabled="!isEditable(FIELD_KEY.applicantName)"
          />
        </el-form-item>
      </el-col>
      <el-col :span="12">
        <el-form-item v-if="!isHidden(FIELD_KEY.leaveType)" label="请假类型">
          <el-input
            :model-value="leaveTypeMap[bizData.leaveType] || bizData.leaveType"
            :disabled="!isEditable(FIELD_KEY.leaveType)"
          />
        </el-form-item>
      </el-col>
      <el-col :span="12">
        <el-form-item v-if="!isHidden(FIELD_KEY.startDate)" label="开始日期">
          <el-input :model-value="bizData.startDate" :disabled="!isEditable(FIELD_KEY.startDate)" />
        </el-form-item>
      </el-col>
      <el-col :span="12">
        <el-form-item v-if="!isHidden(FIELD_KEY.endDate)" label="结束日期">
          <el-input :model-value="bizData.endDate" :disabled="!isEditable(FIELD_KEY.endDate)" />
        </el-form-item>
      </el-col>
      <el-col :span="12">
        <el-form-item v-if="!isHidden(FIELD_KEY.days)" label="天数">
          <el-input :model-value="bizData.days + ' 天'" :disabled="!isEditable(FIELD_KEY.days)" />
        </el-form-item>
      </el-col>
      <el-col :span="24">
        <el-form-item v-if="!isHidden(FIELD_KEY.reason)" label="请假事由">
          <el-input
            :model-value="bizData.reason"
            type="textarea"
            :rows="2"
            :disabled="!isEditable(FIELD_KEY.reason)"
          />
        </el-form-item>
      </el-col>
    </el-row>

    <!-- 统一打印套打 & 业务附件底座集成 -->
    <template v-if="bizData?.id">
      <el-divider style="margin: 12px 0" />
      <div class="mb-2 flex items-center justify-between">
        <span class="text-sm font-medium text-gray-700">附件与打印套打</span>
        <div class="flex items-center gap-2">
          <el-button size="small" type="primary" plain :loading="printing" @click="handlePrintPreview">
            打印审批单 (PDF)
          </el-button>
          <el-button size="small" type="success" plain :loading="archiving" @click="handlePrintArchive">
            归档审批单
          </el-button>
        </div>
      </div>

      <el-tabs v-model="activeAttachTab" class="leave-attach-tabs">
        <el-tab-pane label="请假附件" name="default">
          <BizAttachment
            biz-type="leave"
            :biz-id="bizData.id"
            slot-key="default"
            :readonly="isFlowFinal"
          />
        </el-tab-pane>
        <el-tab-pane label="打印归档件" name="print_archive">
          <BizAttachment
            ref="archiveAttachRef"
            biz-type="leave"
            :biz-id="bizData.id"
            slot-key="print_archive"
            readonly
          />
        </el-tab-pane>
      </el-tabs>
    </template>
  </el-form>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import { ElMessage } from "element-plus";
import { useFieldPerm } from "@/hooks/useFieldPerm";
import BizAttachment from "@/components/BizAttachment/index.vue";
import { PrintAPI } from "@/api/print";

/**
 * 请假申请业务卡片组件
 *
 * props 约定（与 bizCardRegistry 中保持一致）：
 *   bizData: 业务数据（由 fetchByInstanceId 返回）
 *   fieldPermissions: 字段权限 Map（来自流程设计器「字段权限」Tab 配置）
 *   isFlowFinal: 流程是否处于终态（终态下所有字段及附件一律不可编辑）
 */
const props = defineProps<{
  bizData: any;
  fieldPermissions: Record<string, "readonly" | "edit" | "hidden">;
  isFlowFinal: boolean;
  bizStatusMap?: Record<number | string, { label: string; type: string }>;
}>();

const activeAttachTab = ref("default");
const archiveAttachRef = ref<InstanceType<typeof BizAttachment> | null>(null);
const printing = ref(false);
const archiving = ref(false);

async function handlePrintPreview() {
  if (!props.bizData?.id) return;
  printing.value = true;
  try {
    const res = await PrintAPI.previewBlob({
      templateCode: "LEAVE_FORM_A4",
      bizType: "leave",
      bizId: props.bizData.id,
      outputFormat: "pdf",
    });
    const contentType = String(res.headers?.["content-type"] || "application/pdf");
    const blob = new Blob([res.data], { type: contentType });
    const url = window.URL.createObjectURL(blob);
    window.open(url, "_blank");
    setTimeout(() => window.URL.revokeObjectURL(url), 60000);
  } finally {
    printing.value = false;
  }
}

async function handlePrintArchive() {
  if (!props.bizData?.id) return;
  archiving.value = true;
  try {
    const ver = await PrintAPI.archive({
      templateCode: "LEAVE_FORM_A4",
      bizType: "leave",
      bizId: props.bizData.id,
    });
    ElMessage.success(`已生成归档 PDF：${ver.originalName} (v${ver.versionNo})`);
    activeAttachTab.value = "print_archive";
    await archiveAttachRef.value?.reload();
  } finally {
    archiving.value = false;
  }
}

/* ---------- 字段权限辅助（公共钩子） ---------- */
const FIELD_KEY = {
  applicantName: "biz_leave_request.applicant_name",
  leaveType: "biz_leave_request.leave_type",
  startDate: "biz_leave_request.start_date",
  endDate: "biz_leave_request.end_date",
  days: "biz_leave_request.days",
  reason: "biz_leave_request.reason",
};

const { isHidden, isEditable } = useFieldPerm(
  computed(() => props.fieldPermissions),
  computed(() => props.isFlowFinal)
);

/* ---------- 业务字典 ---------- */
const leaveTypeMap: Record<string, string> = {
  annual: "年假", personal: "事假", sick: "病假",
  marriage: "婚假", maternity: "产假", compensatory: "调休",
};
</script>

<style scoped lang="scss">
.flow-form {
  :deep(.el-input__wrapper.is-disabled) {
    background-color: transparent;
    box-shadow: 0 0 0 1px transparent inset;
  }
  :deep(.el-input.is-disabled .el-input__inner) {
    color: var(--el-text-color-regular);
  }
}

.leave-attach-tabs {
  :deep(.el-tabs__header) {
    margin-bottom: 10px;
  }
}
</style>
