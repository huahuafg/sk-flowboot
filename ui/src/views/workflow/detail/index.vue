<template>
  <div v-loading="loading" class="detail-page">
    <!-- 顶部栏 -->
    <div class="detail-header">
      <div class="detail-header__left">
        <el-button text @click="handleBack">
          <el-icon><ArrowLeft /></el-icon> 返回
        </el-button>
        <el-divider direction="vertical" />
        <span class="detail-header__title">
          {{ instanceInfo?.bizTitle || instanceInfo?.flowName || "流程详情" }}
        </span>
        <el-tag
          v-if="instanceInfo?.flowName && instanceInfo?.bizTitle && instanceInfo.flowName !== instanceInfo.bizTitle"
          type="info"
          effect="plain"
          size="small"
          class="ml-8"
        >
          {{ instanceInfo.flowName }}
        </el-tag>
        <el-tag
          v-if="instanceInfo"
          :type="(getStatusInfo(instanceInfo.flowStatus) as any).type"
          size="small"
          class="ml-8"
        >
          {{ getStatusInfo(instanceInfo.flowStatus).label }}
        </el-tag>
      </div>
      <div class="detail-header__right">
        <span class="text-secondary">发起人: {{ instanceInfo?.createByName || instanceInfo?.createBy || "-" }}</span>
        <span class="text-secondary ml-16">发起时间: {{ fmtTime(instanceInfo?.createTime) }}</span>
      </div>
    </div>

    <el-tabs v-model="activeDetailTab" class="detail-tabs">
      <el-tab-pane label="表单与审批" name="form">
        <el-row :gutter="16" class="detail-body">
      <!-- 左侧：业务表单（动态化渲染） -->
      <el-col :xs="24" :lg="15">
        <!-- 业务卡片：有已注册组件 + 有数据 -->
        <el-card
          v-if="bizCardMeta && BizCardComponent && bizData"
          v-loading="bizLoading"
          shadow="never"
          class="mb-12 card-flow"
        >
          <template #header>
            <div class="card-title-row">
              <div class="card-title-left">
                <span class="card-title">{{ bizCardMeta.title }}</span>
                <el-tag
                  v-if="bizData.status != null"
                  :type="(getBizStatusInfo(bizData.status) as any).type"
                  size="small"
                  class="ml-8"
                >
                  单据状态：{{ getBizStatusInfo(bizData.status).label }}
                </el-tag>
              </div>
              <span class="card-subtitle">{{ bizData.deptName || "" }}</span>
            </div>
          </template>
          <component
            :is="BizCardComponent"
            :biz-data="bizData"
            :field-permissions="fieldPermissions"
            :is-flow-final="isFlowStatusFinal(instanceInfo?.flowStatus)"
            :biz-status-map="bizCardMeta.bizStatusMap"
          />
        </el-card>

        <!-- 未注册 flowCode 的兜底卡片 -->
        <el-card v-else shadow="never" class="mb-12 card-flow">
          <template #header><span class="card-title">业务表单</span></template>
          <el-empty
            :description="bizCardMeta ? '暂无关联业务数据' : `当前流程（${instanceInfo?.flowCode || '未知'}）未接入业务卡片，请在 bizCardRegistry.ts 中注册`"
            :image-size="60"
          />
        </el-card>

        <!-- 审批操作区 - 仅当前办理人且非终态可见 -->
        <el-card v-if="isCurrentHandler && !isFlowStatusFinal(instanceInfo?.flowStatus)" shadow="never" class="card-flow">
          <template #header>
            <div class="card-title-row">
              <span class="card-title">审批操作</span>
              <el-tooltip placement="bottom" width="320" raw-content>
                <template #content>
                  <div class="op-help-content">
                    <div class="op-help-group-title">审批操作说明</div>
                    <div v-for="opt in displayOpOptions" :key="opt.value" class="op-help-item">
                      <span class="op-help-label">{{ opt.label }}</span>
                      <span class="op-help-desc">{{ opHelpDisplay(opt.value) }}</span>
                    </div>
                    <el-divider style="margin: 6px 0; border-color: rgba(255,255,255,0.2)" />
                    <div class="op-help-group-title">节点类型说明</div>
                    <div v-for="item in flowHelpMap" :key="item.label" class="op-help-item">
                      <span class="op-help-label">{{ item.label }}</span>
                      <span class="op-help-desc">{{ item.desc }}</span>
                    </div>
                  </div>
                </template>
                <el-icon class="help-icon" :size="16"><QuestionFilled /></el-icon>
              </el-tooltip>
            </div>
          </template>

          <!-- 操作类型选择 -->
          <el-radio-group v-model="opType" class="op-radio-group" :disabled="operationsDisabled">
            <el-radio v-for="opt in displayOpOptions" :key="opt.value" :value="opt.value" size="small" :disabled="operationsDisabled">
              {{ opt.label }}
            </el-radio>
          </el-radio-group>

          <!-- 审批通过时：显示下一步节点和办理人 -->
          <div v-if="opType === 'approve' && nextNodeInfo.length > 0" class="op-section">
            <div class="next-node-info">
              <span class="op-label">
                下一步:
                <span v-if="nextNodeInfo.length > 1" class="parallel-badge">并行审批</span>
              </span>
              <div v-for="n in nextNodeInfo" :key="n.nodeCode" class="next-node-select-row">
                <span class="next-node-name">{{ n.nodeName }}</span>
                <template v-if="n.handlers && n.handlers.length > 1">
                  <el-select
                    v-model="nextHandlerSelected[n.nodeCode]"
                    size="small"
                    class="next-node-select"
                    :disabled="operationsDisabled"
                    @change="(val: string) => nextHandlerSelected[n.nodeCode] = val"
                  >
                    <el-option
                      v-for="h in n.handlers"
                      :key="h.id"
                      :label="h.name"
                      :value="h.id"
                    />
                  </el-select>
                </template>
                <template v-else-if="n.handlers && n.handlers.length === 1 && n.handlers[0].name">
                  <span class="next-node-assignee">- {{ n.handlers[0].name }}</span>
                </template>
              </div>
              <el-icon v-if="loadingNextNode" class="is-loading"><Loading /></el-icon>
            </div>
          </div>

          <!-- 驳回时：显示退回目标节点 + 一票否决影响范围 -->
          <div v-if="opType === 'reject'" class="op-section">
            <el-alert
              v-if="rejectPreview?.rejectable"
              type="warning"
              :closable="false"
              class="reject-preview-alert"
            >
              <template #title>
                驳回至：{{ rejectPreview.targetNodeName }}
              </template>
              <template v-if="(rejectPreview.invalidateTasks || []).length > 0 && rejectVetoText">
                <div class="reject-veto-text">{{ rejectVetoText }}</div>
                <div
                  v-for="(t, i) in rejectPreview.invalidateTasks"
                  :key="'inv' + i"
                  class="reject-veto-text"
                >
                  {{ t.nodeName }}<template v-if="t.handlers?.length">（{{ t.handlers.join("、") }}）</template>
                </div>
              </template>
            </el-alert>
            <el-alert
              v-else
              type="error"
              :closable="false"
              class="reject-preview-alert"
              :title="rejectPreview?.reason || '当前节点无可驳回的前置节点'"
            />
          </div>

          <!-- 审批意见 -->
          <div class="op-section">
            <div class="op-phrase-bar">
              <span class="op-phrase-label">快捷短语:</span>
              <el-tag
                v-for="phrase in approvalPhrases"
                :key="phrase"
                size="small"
                class="op-phrase-tag"
                :class="{ 'is-disabled': operationsDisabled }"
                @click="!operationsDisabled && (opinion = phrase)"
              >
                {{ phrase }}
              </el-tag>
            </div>
            <el-input
              v-model="opinion"
              type="textarea"
              :rows="2"
              placeholder="请输入审批意见..."
              class="op-opinion"
              :disabled="operationsDisabled"
            />
          </div>

          <!-- 驳回至指定节点：节点选择 -->
          <div v-if="opType === 'rejectToNode'" class="op-section">
            <el-select
              v-model="rejectTargetNode"
              placeholder="请选择驳回目标节点"
              style="width: 100%"
              :disabled="operationsDisabled"
            >
              <el-option v-if="rejectNodes.length === 0" label="（无可驳回的前置节点）" value="" disabled />
              <el-option v-for="n in rejectNodes" :key="n.value" :label="n.label" :value="n.value" />
            </el-select>
            <el-alert
              v-if="rejectTargetNode && rejectPreview?.rejectable"
              type="warning"
              :closable="false"
              class="reject-preview-alert"
            >
              <template #title>
                驳回至：{{ selectedRejectNodeLabel }}
              </template>
              <template v-if="(rejectPreview.invalidateTasks || []).length > 0 && rejectVetoText">
                <div class="reject-veto-text">{{ rejectVetoText }}</div>
                <div
                  v-for="(t, i) in rejectPreview.invalidateTasks"
                  :key="'rtn' + i"
                  class="reject-veto-text"
                >
                  {{ t.nodeName }}<template v-if="t.handlers?.length">（{{ t.handlers.join("、") }}）</template>
                </div>
              </template>
            </el-alert>
            <div v-if="rejectNodes.length === 0" class="reject-preview-hint" style="margin-top: 4px">
              当前无可驳回的前置审批节点
            </div>
          </div>

          <!-- 转办/委派：选人 -->
          <div v-if="opType === 'transfer' || opType === 'delegate'" class="op-section">
            <div class="user-picker-row">
              <span class="op-label">{{ opType === 'transfer' ? '转办人' : '委派人' }}:</span>
              <el-tag v-if="selectedUser" closable class="user-tag" :disabled="operationsDisabled" @close="selectedUser = null">
                {{ selectedUser.name }}
              </el-tag>
              <el-button size="small" :disabled="operationsDisabled" @click="openUserPicker">
                <el-icon><User /></el-icon> {{ inlinePickerVisible ? '收起选择' : '选择办理人' }}
              </el-button>
            </div>
            <InlineUserPicker
              v-if="!operationsDisabled"
              v-model="inlinePickerVisible"
              :title="userPickerTitle"
              :multiple="false"
              @pick-user="onInlinePickUser"
              @remove-user="onInlineRemoveUser"
              @confirm="onPickerConfirmSingle"
            />
          </div>

          <!-- 加签：多人选（全员范围，内嵌面板） -->
          <div v-if="opType === 'addSign'" class="op-section">
            <div class="user-picker-row">
              <span class="op-label">加签人:</span>
              <el-tag
                v-for="u of Array.from(selectedUsers.values())"
                :key="u.id"
                closable
                class="user-tag"
                :disabled="operationsDisabled"
                @close="removeUser(u.id)"
              >
                {{ u.name }}
              </el-tag>
              <el-button size="small" :disabled="operationsDisabled" @click="openUserPicker">
                <el-icon><User /></el-icon> {{ inlinePickerVisible ? '收起选择' : '选择办理人' }}
              </el-button>
            </div>
            <InlineUserPicker
              v-if="!operationsDisabled"
              v-model="inlinePickerVisible"
              :title="userPickerTitle"
              :multiple="true"
              :selected-ids="selectedUsers"
              @pick-user="onInlinePickUser"
              @remove-user="onInlineRemoveUser"
              @confirm-multiple="onPickerConfirmMultipleItems"
            />
          </div>

          <!-- 减签：候选 = 当前流程在途待办的办理人（不含自己），勾选后提交即移除其待办 -->
          <div v-if="opType === 'reduction'" class="op-section">
            <div class="user-picker-row">
              <span class="op-label">减签人:</span>
              <el-tag
                v-for="u of Array.from(selectedUsers.values())"
                :key="u.id"
                closable
                class="user-tag"
                :disabled="operationsDisabled"
                @close="removeUser(u.id)"
              >
                {{ u.name }}
              </el-tag>
            </div>
            <div v-if="reductionCandidates.length > 0" class="reduction-candidates">
              <div class="reduction-title">当前流程在途待办办理人（勾选后提交，将移除其待办、退出本流程办理）：</div>
              <el-checkbox
                v-for="c in reductionCandidates"
                :key="c.id"
                :model-value="selectedUsers.has(c.id)"
                :disabled="operationsDisabled"
                class="reduction-check"
                @change="(v: any) => toggleReductionCandidate(c, !!v)"
              >
                {{ c.name }}
              </el-checkbox>
            </div>
            <div v-else class="reduction-empty">当前流程没有其他在途办理人，无法减签</div>
          </div>

          <!-- 提交按钮 -->
          <div class="op-section op-action">
            <el-button
              type="primary"
              size="large"
              :loading="submitting"
              :disabled="operationsDisabled && opType !== 'terminate'"
              :class="{ 'is-danger': opType === 'terminate' || opType === 'reject' || opType === 'rejectToNode' }"
              @click="handleSubmit"
            >
              {{ submitting ? '提交中...' : (opType === 'approve' ? (isAtStartNode ? '重新提交' : '通过') : opType === 'reject' ? '驳回' : '提交') }}
            </el-button>
          </div>
        </el-card>
      </el-col>

      <!-- 右侧：流程信息 + 审批轨迹（两个独立区域，默认折叠） -->
      <el-col :xs="24" :lg="9">
        <!-- 流程信息 -->
        <el-collapse v-model="flowInfoPanels" class="flow-panels mb-12">
          <el-collapse-item name="flowInfo">
            <template #title>
              <span class="card-title">流程信息</span>
            </template>
            <div class="flow-info">
              <div class="flow-info-row">
                <span class="info-label">当前节点</span>
                <span class="info-value">{{ instanceInfo?.nodeName || "-" }}</span>
              </div>
              <div class="flow-info-row">
                <span class="info-label">流程状态</span>
                <span>
                  <el-tag v-if="instanceInfo" :type="(getStatusInfo(instanceInfo.flowStatus) as any).type" size="small">
                    {{ getStatusInfo(instanceInfo.flowStatus).label }}
                  </el-tag>
                </span>
              </div>
              <div class="flow-info-row">
                <span class="info-label">流程名称</span>
                <span class="info-value">{{ instanceInfo?.flowName || "-" }}</span>
              </div>
              <div class="flow-info-row">
                <span class="info-label">发起人</span>
                <span class="info-value">{{ instanceInfo?.createByName || instanceInfo?.createBy || "-" }}</span>
              </div>
              <div class="flow-info-row">
                <span class="info-label">发起时间</span>
                <span class="info-value">{{ fmtTime(instanceInfo?.createTime) }}</span>
              </div>
              <div class="flow-info-row">
                <span class="info-label">更新时间</span>
                <span class="info-value">{{ fmtTime(instanceInfo?.updateTime) }}</span>
              </div>
              <div v-if="currentNodeHandlers.length > 0" class="flow-info-row">
                <span class="info-label">当前处理人</span>
                <span class="info-value">{{ currentNodeHandlers.map(h => h.name).filter(Boolean).join('、') }}</span>
              </div>
              <div v-if="nextNodeInfo.length > 0" class="flow-info-row flow-info-row--next">
                <span class="info-label">
                  下一步
                  <span v-if="nextNodeInfo.length > 1" class="parallel-badge flow-info-parallel-badge">并行审批</span>
                </span>
                <div class="next-node-detail">
                  <div v-for="n in nextNodeInfo" :key="n.nodeCode" class="next-node-item">
                    <span class="next-node-name">{{ n.nodeName }}</span>
                    <template v-if="n.handlers && n.handlers.filter(h => h.name).length > 0">
                      <span class="next-node-assignee">- {{ n.handlers.map(h => h.name).filter(Boolean).join('、') }}</span>
                    </template>
                    <template v-else-if="n.nodeType === 2">
                      <span class="text-secondary">- 流程结束</span>
                    </template>
                  </div>
                </div>
              </div>
            </div>
          </el-collapse-item>
        </el-collapse>

        <!-- 审批轨迹 -->
        <el-collapse v-model="tracePanels" class="flow-panels">
          <el-collapse-item name="trace">
            <template #title>
              <span class="card-title">审批轨迹</span>
            </template>
            <div v-if="traceList.length > 0" class="trace-timeline">
            <div
              v-for="(item, index) in traceList"
              :key="item.id || index"
              class="trace-node"
            >
              <div class="trace-dot" :style="{ borderColor: getTraceColor(item) }">
                <div class="trace-dot-inner" :style="{ background: getTraceColor(item) }"></div>
              </div>
              <div v-if="index < traceList.length - 1" class="trace-line" :style="{ background: getTraceColor(item) }"></div>
              <div class="trace-content">
                <div class="trace-header">
                  <span class="trace-node-name" :class="{ 'trace-invalid': String(item.flowStatus) === '10' }">{{ item.nodeName || item.nodeCode }}</span>
                  <el-tag size="small" :type="getTraceType(item) as any">
                    {{ traceStatusLabel(item) }}
                  </el-tag>
                </div>
                <div class="trace-meta">
                  <span v-if="item.approverName" class="trace-approver">{{ item.approverName }}</span>
                  <span v-else-if="item.approver" class="trace-approver">{{ item.approver }}</span>
                  <span v-if="item.cooperateType" class="trace-coop">({{ item.cooperateTypeName || item.cooperateType }})</span>
                  <span class="trace-time">{{ fmtTime(item.updateTime || item.createTime) }}</span>
                </div>
                <div v-if="item.message" class="trace-message">{{ item.message }}</div>
              </div>
            </div>
          </div>
          <el-empty v-else description="暂无审批记录" :image-size="50" />
          </el-collapse-item>
        </el-collapse>
      </el-col>
    </el-row>
      </el-tab-pane>

      <el-tab-pane label="流程图" name="chart">
        <FlowChartViewer
          ref="flowChartRef"
          :instance-id="instanceId"
          :active="activeDetailTab === 'chart'"
        />
      </el-tab-pane>
    </el-tabs>

    <!-- 选人弹窗 -->
    <UserPickerDialog
      v-model="userPickerVisible"
      :title="userPickerTitle"
      :multiple="userPickerMultiple"
      @confirm="onPickerConfirmSingle"
      @confirm-multiple="onPickerConfirmMultipleItems"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  approveFlow,
  transferFlow,
  delegateFlow,
  revokeFlow,
  addSignFlow,
  reductionFlow,
  terminateFlow,
  getInstanceDetail,
  getInstanceTrace,
  previewNextNodes,
  listFieldPermission,
  getRejectPreview,
} from "@/api/workflow";
import UserPickerDialog from "./UserPickerDialog.vue";
import InlineUserPicker from "./components/InlineUserPicker.vue";
import FlowChartViewer from "./components/FlowChartViewer.vue";
import { getBizCardMetaByFlowCode, type BizCardMeta } from "./bizCardRegistry";
import { getBizApprovalApisByFlowCode, type BizApprovalApis } from "./bizApprovalRegistry";
import { useButtonPermission, type OpTypeValue as OpType } from "../hooks/useButtonPermission";
import { useUserStore } from "@/stores/user";

const route = useRoute();
const router = useRouter();
const instanceId = ref<string>(route.params.id as string);

/* ---------- 流程/业务数据 ---------- */
const activeDetailTab = ref<"form" | "chart">("form");
const flowChartRef = ref<InstanceType<typeof FlowChartViewer> | null>(null);
const instanceInfo = ref<any>(null);

/** 右侧折叠面板展开项：流程信息/审批轨迹 各自独立，默认全部展开 */
const flowInfoPanels = ref<string[]>(["flowInfo"]);
const tracePanels = ref<string[]>(["trace"]);
const traceList = ref<any[]>([]);
const loading = ref(false);
const bizLoading = ref(false);
const fieldPermissions = ref<Record<string, "readonly" | "edit" | "hidden">>({});
const currentTaskId = ref<string | null>(null);

/** 通用业务数据容器（替换原来的 leaveData/leaveId） */
const bizData = ref<any>(null);
const bizId = ref<string | number | null>(null);

/** 当前流程对应的业务卡片元信息（按主表绑定异步解析，一表多流程兼容） */
const bizCardMeta = ref<BizCardMeta | null>(null);

/** 当前流程对应的业务审批接口（按主表绑定异步解析） */
const bizApprovalApis = ref<BizApprovalApis>({});

/** 根据流程编码解析业务注册表（卡片 + 审批接口），未注册业务保持空值 */
async function resolveBizRegistries(flowCode: string) {
  const [meta, apis] = await Promise.all([
    getBizCardMetaByFlowCode(flowCode),
    getBizApprovalApisByFlowCode(flowCode),
  ]);
  bizCardMeta.value = meta;
  bizApprovalApis.value = apis;
}

/** 异步业务卡片组件（配合 defineAsyncComponent 支持懒加载） */
const BizCardComponent = computed(() => {
  const meta = bizCardMeta.value;
  if (!meta?.component) return null;
  // 支持异步组件（() => import(...)）与同步组件两种注册方式
  return typeof meta.component === "function"
    ? defineAsyncComponent(meta.component as any)
    : meta.component;
});

/* ---------- 审批操作 ---------- */
/** 操作类型（类型定义见 useButtonPermission.ts，统一复用） */
const opType = ref<OpType>("approve");
const opinion = ref("");
const submitting = ref(false);

/** 下一步节点信息（含处理人列表） */
const nextNodeInfo = ref<{
  nodeCode: string;
  nodeName: string;
  nodeType: number;
  permissionFlag: string;
  handlers: { id: string; name: string }[];
}[]>([]);

/** 当前节点处理人列表 */
const currentNodeHandlers = ref<{ id: string; name: string }[]>([]);

const loadingNextNode = ref(false);

/** 下一步节点处理人选择（nodeCode → handlerId）*/
const nextHandlerSelected = ref<Record<string, string>>({});

/** 操作类型帮助说明 */
const opHelpMap: Record<string, string> = {
  approve: "审批通过，流程流转至下一步节点",
  reject: "驳回，流程退回至上一节点",
  rejectToNode: "驳回至指定节点，可自由选择目标节点",
  transfer: "转办：将当前任务完全转交他人办理，转交后您不再是该任务的办理人",
  delegate: "委派：求助他人给出审批意见，最终由您参考意见后决定是否通过",
  addSign: "加签，中途邀请其他人一起参与办理",
  reduction: "减签，中途让某些人不参与办理",
  terminate: "终止流程，流程立即结束不可恢复",
};

/** 流程节点类型说明 */
const flowHelpMap = [
  { label: "会签", desc: "同一节点多人审批，需全部通过(100%)才可进入下一步" },
  { label: "票签", desc: "同一节点多人审批，超半数通过(>50%)即可进入下一步" },
  { label: "或签", desc: "同一节点多人审批，任意一人通过即进入下一步" },
  { label: "并行审批", desc: "流程同时流向多个分支节点，各分支独立审批，全部完成后汇合" },
];

/** 审批快捷短语 */
const approvalPhrases = ["请阅", "拟同意", "同意", "已阅", "请核实", "请确认", "请补充材料", "不同意"];

/** 选人面板状态 */
const userPickerVisible = ref(false);
const inlinePickerVisible = ref(false);
const userPickerTitle = ref("选择办理人");
const userPickerMultiple = ref(false);

/** 单选：{ id: 纯ID, name: 显示名 } */
interface PickedUser { id: string; name: string; }
const selectedUser = ref<PickedUser | null>(null);
/** 多选：纯ID -> {id, name} */
const selectedUsers = reactive<Map<string, PickedUser>>(new Map());

/** 从 storageId (user:8 / role:4 / dept:3) 中剥掉前缀提取纯ID */
function stripPrefix(storageId: string): string {
  if (!storageId) return "";
  const idx = storageId.indexOf(":");
  return idx >= 0 ? storageId.slice(idx + 1) : storageId;
}

/** 选人-单选回调：返回格式 "user:8"，剥前缀 + 解析显示名 */
function onUserPickerConfirm(storageId: string, handlerName?: string) {
  const pureId = stripPrefix(storageId);
  if (!pureId) return;
  const op = opType.value;
  const displayName = handlerName || pureId;
  if (op === "addSign" || op === "reduction") {
    if (!selectedUsers.has(pureId)) {
      selectedUsers.set(pureId, { id: pureId, name: displayName });
    }
  } else {
    selectedUser.value = { id: pureId, name: displayName };
  }
}

/** 选人-多选回调 */
function onUserPickerConfirmMultiple(items: { storageId: string; handlerName: string }[]) {
  if (!items || items.length === 0) return;
  for (const it of items) {
    const pureId = stripPrefix(it.storageId);
    if (!pureId) continue;
    if (!selectedUsers.has(pureId)) {
      selectedUsers.set(pureId, { id: pureId, name: it.handlerName || pureId });
    }
  }
}

function removeUser(id: string) {
  selectedUsers.delete(id);
}

/** 打开或收起内嵌选人面板 */
function openUserPicker() {
  syncPickerMeta(opType.value);
  inlinePickerVisible.value = !inlinePickerVisible.value;
}

/** 按操作类型同步选人面板标题与单选/多选标记 */
function syncPickerMeta(op: OpType) {
  if (op === "addSign") {
    userPickerTitle.value = "选择加签人";
    userPickerMultiple.value = true;
  } else if (op === "transfer") {
    userPickerTitle.value = "选择转办人";
    userPickerMultiple.value = false;
  } else if (op === "delegate") {
    userPickerTitle.value = "选择委派人";
    userPickerMultiple.value = false;
  } else {
    userPickerTitle.value = "选择办理人";
    userPickerMultiple.value = true;
  }
}

/** 内嵌选人 - 单选实时回调 */
function onInlinePickUser(item: { id: string; name: string }) {
  if (!item) return;
  if (userPickerMultiple.value) {
    // 多选（加签/减签）模式：累加或移除
    if (selectedUsers.has(item.id)) {
      selectedUsers.delete(item.id);
    } else {
      selectedUsers.set(item.id, item);
    }
  } else {
    // 单选（转办/委派）直接选中并折叠
    selectedUser.value = item;
    inlinePickerVisible.value = false;
  }
}

/** 内嵌选人 - 移除用户 */
function onInlineRemoveUser(id: string) {
  selectedUsers.delete(id);
}

/**
 * 减签候选：当前实例在途待办的办理人（排除自己）。
 * 减签语义是移除其在本流程的进行中待办，候选只能来自当前待办持有人，而非全员。
 */
const reductionCandidates = computed<{ id: string; name: string }[]>(() => {
  const me = String(useUserStore().userInfo?.userId ?? "");
  return currentNodeHandlers.value.filter((h) => String(h.id) !== me);
});

/** 减签候选勾选切换 */
function toggleReductionCandidate(u: { id: string; name: string }, checked: boolean) {
  if (checked) {
    selectedUsers.set(u.id, u);
  } else {
    selectedUsers.delete(u.id);
  }
}

/* ---------- 操作类型选项（随节点按钮权限动态过滤） ---------- */
/** 当前节点扩展属性（含 new_tabs1 按钮权限），由实例详情接口返回 */
const currentNodeExt = ref<Record<string, any>>({});
const { opOptions, isOpAllowed } = useButtonPermission(currentNodeExt);

/** 若当前选中的操作类型被按钮权限过滤，则回退到默认的「审批通过」 */
watch(opOptions, () => {
  if (!isOpAllowed(opType.value)) {
    opType.value = "approve";
  }
});

/** 是否回退到了开始节点（nodeType=0）：发起人重新提交场景 */
const isAtStartNode = computed(() => Number((instanceInfo.value as any)?.nodeType) === 0);

/** 展示用操作选项：开始节点上「审批通过」动态显示为「重新提交」 */
const displayOpOptions = computed(() =>
  opOptions.value.map((o) =>
    o.value === "approve" && isAtStartNode.value ? { ...o, label: "重新提交" } : o
  )
);

/** 操作说明文案（配合 displayOpOptions 使用） */
function opHelpDisplay(value: string): string {
  if (value === "approve" && isAtStartNode.value) {
    return "重新提交，表单重新进入审批环节";
  }
  return opHelpMap[value] || "";
}

/** 全局禁用条件：提交中 或 非当前办理人 或 流程已终态 */
const operationsDisabled = computed(() => {
  return submitting.value
    || !isCurrentHandler.value
    || isFlowStatusFinal(instanceInfo.value?.flowStatus);
});

/**
 * 统一调用审批接口（优先业务专用接口，回退通用接口）
 * @param action  动作名
 * @param payload 流程审批 payload
 */
async function callApprovalApi(action: keyof typeof bizApprovalApis.value, payload: any) {
  const bizApi = bizApprovalApis.value?.[action];
  if (bizApi && bizId.value) {
    // 业务专用接口：第一个参数为业务 ID
    return await (bizApi as any)(bizId.value, payload);
  }
  // 回退：通用流程接口
  const genericMap: Record<string, any> = {
    approve: approveFlow,
    revoke: revokeFlow,
    terminate: terminateFlow,
    transfer: transferFlow,
    delegate: delegateFlow,
    addSign: addSignFlow,
    reduction: reductionFlow,
  };
  const genericApi = genericMap[action];
  if (!genericApi) throw new Error(`未知审批动作: ${action}`);
  return await genericApi(payload);
}

/* ---------- 操作拦截后提交 ---------- */
async function handleSubmit() {
  if (operationsDisabled.value && opType.value !== "terminate") {
    ElMessage.warning("当前状态不可执行操作");
    return;
  }
  if (submitting.value) return;
  submitting.value = true;
  try {
    if (opType.value === "terminate") {
      await ElMessageBox.confirm("确定终止当前流程？终止后不可恢复。", "警告", {
        type: "warning",
        confirmButtonText: "确定终止",
        confirmButtonClass: "el-button--danger",
      });
      try {
        const data = {
          instanceId: instanceId.value,
          handler: "",
          message: opinion.value || "流程终止",
        };
        await callApprovalApi("terminate", data);
        ElMessage.success("流程已终止");
        opinion.value = "";
        await loadData();
        // 终止后表单已不在用户名下，自动关闭详情页
        setTimeout(closeDetailPage, 500);
        return;
      } catch (e: any) {
        const msg = e?.message || e?.msg || "终止流程失败，可能流程已结束或非激活状态";
        ElMessage.error(msg);
        return;
      }
    }

    if (!currentTaskId.value) {
      ElMessage.warning("当前无待办任务");
      return;
    }

    const taskId = currentTaskId.value;

    switch (opType.value) {
      case "approve": {
        if (nextNodeInfo.value.length === 0) {
          ElMessage.warning(`当前节点${isAtStartNode.value ? "重新提交" : "审批通过"}后无下一步节点，请检查流程定义`);
          return;
        }
        for (const n of nextNodeInfo.value) {
          if (n.nodeType !== 2 && (!n.handlers || n.handlers.length === 0)) {
            ElMessage.warning(`下一节点「${n.nodeName}」未匹配到有效处理人，请检查组织架构角色或流程配置`);
            return;
          }
        }
        if (!opinion.value.trim()) {
          ElMessage.warning("请填写审批意见");
          return;
        }
        const payload = {
          taskId, instanceId: instanceId.value, skipType: "PASS",
          message: opinion.value || "", handler: "",
        };
        await callApprovalApi("approve", payload);
        ElMessage.success(isAtStartNode.value ? "已重新提交" : "审批通过");
        break;
      }
      case "reject": {
        if (!rejectPreview.value?.rejectable) {
          ElMessage.warning(rejectPreview.value?.reason || "当前节点无可驳回的前置节点，无法驳回");
          return;
        }
        // 提交前明确告知驳回后果：退回目标 + 动态作废范围
        const targetName = rejectPreview.value.targetNodeName || "上一节点";
        const invTasks: any[] = rejectPreview.value.invalidateTasks || [];
        let confirmMsg = `确定驳回？流程将退回至「${targetName}」，该节点处理人需重新办理。`;
        if (invTasks.length > 0 && rejectVetoText.value) {
          const invLines = invTasks
            .map((t: any) => `· ${t.nodeName}${t.handlers?.length ? `（${t.handlers.join("、")}）` : ""}`)
            .join("\n");
          confirmMsg += `\n\n${rejectVetoText.value}\n${invLines}`;
        }
        await ElMessageBox.confirm(confirmMsg, "驳回确认", {
          type: "warning",
          confirmButtonText: "确定驳回",
          cancelButtonText: "取消",
        });
        const payload = { taskId, instanceId: instanceId.value, skipType: "REJECT", message: opinion.value || "驳回", handler: "" };
        await callApprovalApi("approve", payload);
        ElMessage.success("已驳回");
        break;
      }
      case "rejectToNode": {
        if (!rejectTargetNode.value) {
          ElMessage.warning("请选择驳回目标节点");
          return;
        }
        const targetLabel = selectedRejectNodeLabel.value;
        const rtnInv: any[] = rejectPreview.value?.invalidateTasks || [];
        let rtnMsg = `确定驳回至「${targetLabel}」？流程将从该节点重走。`;
        if (rtnInv.length > 0 && rejectVetoText.value) {
          const invLines = rtnInv
            .map((t: any) => `· ${t.nodeName}${t.handlers?.length ? `（${t.handlers.join("、")}）` : ""}`)
            .join("\n");
          rtnMsg += `\n\n${rejectVetoText.value}\n${invLines}`;
        }
        await ElMessageBox.confirm(rtnMsg, "驳回确认", {
          type: "warning",
          confirmButtonText: "确定驳回",
          cancelButtonText: "取消",
        });
        const payload = {
          instanceId: instanceId.value,
          handler: "",
          nodeCode: rejectTargetNode.value,
          message: opinion.value || `驳回至${targetLabel}`,
        };
        await callApprovalApi("revoke", payload);
        ElMessage.success("已驳回至指定节点");
        break;
      }
      case "transfer": {
        if (!selectedUser.value) { ElMessage.warning("请选择转办人"); return; }
        await ElMessageBox.confirm(
          `确定将任务转办给「${selectedUser.value.name}」？转办后您将不再是该任务的办理人。`,
          "转办确认",
          { type: "warning", confirmButtonText: "确定转办", cancelButtonText: "取消" }
        );
        const payload = { taskId, instanceId: instanceId.value, handler: "", nextHandler: selectedUser.value.id, message: opinion.value || "转办" };
        await callApprovalApi("transfer", payload);
        ElMessage.success("转办成功");
        break;
      }
      case "delegate": {
        if (!selectedUser.value) { ElMessage.warning("请选择委派人"); return; }
        await ElMessageBox.confirm(
          `确定委派给「${selectedUser.value.name}」？对方办理后任务将回到您这里，由您决定最终意见。`,
          "委派确认",
          { type: "warning", confirmButtonText: "确定委派", cancelButtonText: "取消" }
        );
        const payload = { taskId, instanceId: instanceId.value, handler: "", nextHandler: selectedUser.value.id, message: opinion.value || "委派" };
        await callApprovalApi("delegate", payload);
        ElMessage.success("委派成功");
        break;
      }
      case "addSign": {
        if (selectedUsers.size === 0) { ElMessage.warning("请选择加签人"); return; }
        const ids = Array.from(selectedUsers.keys());
        const addNames = Array.from(selectedUsers.values()).map((u) => u.name).join("、");
        await ElMessageBox.confirm(
          `确定加签「${addNames}」？加签后流程需等待其办理后才会继续。`,
          "加签确认",
          { type: "warning", confirmButtonText: "确定加签", cancelButtonText: "取消" }
        );
        const payload = { taskId, instanceId: instanceId.value, handler: "", addHandlers: ids, message: opinion.value || "加签" };
        await callApprovalApi("addSign", payload);
        ElMessage.success("加签成功");
        break;
      }
      case "reduction": {
        if (selectedUsers.size === 0) { ElMessage.warning("请选择减签人"); return; }
        const rds = Array.from(selectedUsers.keys());
        const rdNames = Array.from(selectedUsers.values()).map((u) => u.name).join("、");
        await ElMessageBox.confirm(
          `确定对「${rdNames}」减签？其待办任务将被移除，不再参与本节点办理。`,
          "减签确认",
          { type: "warning", confirmButtonText: "确定减签", cancelButtonText: "取消" }
        );
        const payload = { taskId, instanceId: instanceId.value, handler: "", reductionHandlers: rds, message: opinion.value || "减签" };
        await callApprovalApi("reduction", payload);
        ElMessage.success("减签成功");
        break;
      }
    }

    opinion.value = "";
    selectedUser.value = null;
    selectedUsers.clear();
    rejectTargetNode.value = "";
    await loadData();
    flowChartRef.value?.reload();
    // 表单已不在当前用户名下（已流转给他人或流程终态）时，自动关闭详情页返回列表
    if (!isCurrentHandler.value) {
      setTimeout(closeDetailPage, 500);
    }
  } catch (e: any) {
    const msg = e?.message || e?.msg || "操作失败";
    ElMessage.error(msg);
  } finally {
    submitting.value = false;
  }
}

/* ---------- 驳回目标节点 ---------- */
/** 「驳回至指定节点」选中的目标节点 */
const rejectTargetNode = ref("");

/** 驳回至指定节点候选：从审批轨迹取实际已办理过的节点（回退语义，天然只含前置节点），去重并排除当前节点 */
const rejectNodes = computed<{ label: string; value: string }[]>(() => {
  const cur = String(instanceInfo.value?.nodeCode || "");
  const seen = new Set<string>();
  const list: { label: string; value: string }[] = [];
  for (const t of traceList.value) {
    if (String(t.skipType || "").toUpperCase() !== "PASS") continue;
    const code = String(t.nodeCode || "");
    if (!code || code === cur || seen.has(code) || !t.nodeName) continue;
    seen.add(code);
    list.push({ label: t.nodeName, value: code });
  }
  return list;
});

/* ---------- 驳回预览（退回目标节点 + 一票否决影响范围） ---------- */
const rejectPreview = ref<any>(null);

/** 「驳回至指定节点」已选目标节点的显示名 */
const selectedRejectNodeLabel = computed(
  () => rejectNodes.value.find((n) => n.value === rejectTargetNode.value)?.label || rejectTargetNode.value
);

/**
 * 驳回影响提示文案（按实际作废范围动态生成，不写死）：
 * - 同节点其余办理人（会签/票签）+ 其他节点（并行分支）同时存在
 * - 仅同节点其余办理人
 * - 仅其他节点待办
 */
const rejectVetoText = computed(() => {
  const inv: any[] = rejectPreview.value?.invalidateTasks || [];
  if (inv.length === 0) return "";
  const cur = String(instanceInfo.value?.nodeCode || "");
  const sameNode = inv.some((t) => String(t.nodeCode || "") === cur);
  const otherNode = inv.some((t) => String(t.nodeCode || "") !== cur);
  if (sameNode && otherNode)
    return "一票否决：当前节点其余办理人及以下节点的进行中待办将被作废，流程从退回节点重走：";
  if (sameNode) return "一票否决：当前节点其余办理人的待办将被作废，流程从退回节点重走：";
  return "驳回影响：以下节点的进行中待办将被作废，流程从退回节点重走：";
});

async function loadRejectPreview() {
  if (!instanceId.value) return;
  try {
    rejectPreview.value = (await getRejectPreview(instanceId.value, currentTaskId.value)) as any;
  } catch {
    rejectPreview.value = null;
  }
}

/* ---------- 下一步节点信息 ---------- */
async function loadNextNodeInfo() {
  const activeNodeCode = (instanceInfo.value as any)?.currentTaskNodeCode || instanceInfo.value?.nodeCode;
  if (!instanceId.value || !activeNodeCode) return;
  const flowCode = instanceInfo.value?.flowCode;
  if (!flowCode) return;
  loadingNextNode.value = true;
  try {
    const res = await previewNextNodes({
      flowCode,
      nodeCode: activeNodeCode,
      instanceId: instanceId.value,
      variables: bizCardMeta.value?.previewVariables?.(instanceInfo.value) || {},
    });
    nextNodeInfo.value = (res as any) || [];
    const selections: Record<string, string> = {};
    for (const n of nextNodeInfo.value) {
      if (n.handlers && n.handlers.length > 0) {
        selections[n.nodeCode] = n.handlers[0].id;
      }
    }
    nextHandlerSelected.value = selections;
  } catch {
    nextNodeInfo.value = [];
  } finally {
    loadingNextNode.value = false;
  }
}

/* ---------- 操作类型变化时加载对应预览/同步选人面板 ---------- */
watch(opType, (val) => {
  // 切换操作类型时：同步面板标题与单/多选标记，清空上一操作的已选，收起面板
  syncPickerMeta(val);
  selectedUser.value = null;
  selectedUsers.clear();
  inlinePickerVisible.value = false;
  if (val === "approve") {
    loadNextNodeInfo();
  } else if (val === "reject" || val === "rejectToNode") {
    loadRejectPreview();
  }
}, { immediate: true });

/* ---------- 生命周期 ---------- */
onMounted(loadData);

async function loadData() {
  if (!instanceId.value) return;
  loading.value = true;
  try {
    const res = await getInstanceDetail(instanceId.value);
    instanceInfo.value = res as any;

    currentNodeExt.value = ((res as any)?.currentNodeExt || {}) as Record<string, any>;
    currentNodeHandlers.value = ((res as any)?.currentNodeHandlers || []) as { id: string; name: string }[];
    currentTaskId.value = (res as any)?.currentTaskId ? String((res as any).currentTaskId) : null;

    // 按流程编码解析业务注册表（卡片 + 审批接口），供后续业务数据加载和审批使用
    const flowCode = (res as any)?.flowCode;
    if (flowCode) {
      await resolveBizRegistries(flowCode);
    }

    const traceRes = await getInstanceTrace(instanceId.value);
    traceList.value = (traceRes as any) || [];

    await loadBizData();
    await loadNextNodeInfo();

    // 字段权限：按真实 flowCode 与当前待办节点编码加载（兼容并行分支）
    try {
      const flowCode = (res as any)?.flowCode;
      const nodeCode = (res as any)?.currentTaskNodeCode || (res as any)?.nodeCode;
      if (flowCode && nodeCode) {
        await loadFieldPermission(flowCode, nodeCode);
      }
    } catch {
      // ignore
    }
  } catch {
    ElMessage.error("加载流程详情失败");
  } finally {
    loading.value = false;
  }
}

/**
 * 动态加载业务数据（按 flowCode 从注册表取对应 API）
 */
async function loadBizData() {
  bizLoading.value = true;
  try {
    const meta = bizCardMeta.value;
    if (!meta?.fetchByInstanceId) {
      // 未注册的 flowCode：清空业务数据
      bizData.value = null;
      bizId.value = null;
      return;
    }
    const res = await meta.fetchByInstanceId(instanceId.value);
    const data = (res as any);
    bizData.value = data;
    bizId.value = data?.id ?? null;
  } catch {
    bizData.value = null;
    bizId.value = null;
  } finally {
    bizLoading.value = false;
  }
}

async function loadFieldPermission(flowCode: string, nodeCode: string) {
  const res = await listFieldPermission(flowCode, nodeCode);
  fieldPermissions.value = ((res as any) || {}) as Record<string, "readonly" | "edit" | "hidden">;
}

/* ---------- 工具 ---------- */
function handleBack() {
  router.push("/workflow/todo");
}

/** 关闭详情页：有来源页面时返回来源列表，否则回落到待办列表 */
function closeDetailPage() {
  if (window.history.state?.back) {
    router.back();
  } else {
    router.push("/workflow/todo");
  }
}

/** 当前用户是否为当前任务的办理人（且流程处于可操作状态） */
const isCurrentHandler = computed(() => {
  if (!currentTaskId.value) return false;
  const status = instanceInfo.value?.flowStatus;
  // 注：9(已退回) 非终态——被驳回到的节点待办仍需当前处理人正常操作
  if (status === "2" || status === "4" || status === "5" || status === "8") return false;
  return true;
});

const flowStatusMap: Record<string, { label: string; type: string }> = {
  "0": { label: "待提交", type: "info" },
  "1": { label: "审批中", type: "warning" },
  "2": { label: "审批通过", type: "success" },
  "4": { label: "终止", type: "danger" },
  "5": { label: "作废", type: "info" },
  "6": { label: "撤销", type: "info" },
  "8": { label: "已完成", type: "success" },
  "9": { label: "已退回", type: "danger" },
};

function getStatusInfo(status: string) {
  return flowStatusMap[status] || { label: "未知", type: "info" };
}

function isFlowStatusFinal(status?: string | number): boolean {
  if (status == null) return false;
  const s = String(status);
  // 注：9(已退回) 不是终态——驳回目标节点的待办任务即携带 flowStatus=9，仍需正常办理
  return ["2", "4", "5", "6", "8"].includes(s);
}

/* ---------- 轨迹美化 ---------- */
/** 轨迹状态标签：开始节点统一展示「已提交」，审批节点优先使用后端 flowStatusLabel */
function traceStatusLabel(item: any): string {
  const st = String(item.flowStatus ?? "");
  const isStart = Number(item.nodeType) === 0 || item.nodeName === "开始";
  if (isStart) {
    if (st === "10") return "已失效";
    if (st === "9") return "已退回";
    if (st === "1") return "待提交";
    return "已提交";
  }
  if (item.flowStatusLabel) return String(item.flowStatusLabel);
  const map: Record<string, string> = {
    "1": "审批中",
    "2": "审批通过",
    "8": "已完成",
    "9": "已退回",
    "10": "已失效",
  };
  if (map[st]) return map[st];
  const s = (item.skipType || "").toUpperCase();
  if (s === "PASS") return "审批通过";
  if (s === "REJECT") return "已退回";
  return "处理中";
}

function getTraceColor(item: any): string {
  const st = String(item.flowStatus ?? "");
  if (st === "10") return "#c0c4cc"; // 已失效（被驳回作废）
  if (st === "9") return "#f56c6c"; // 已退回
  if (st === "1") return "#409eff"; // 审批中
  const s = (item.skipType || "").toUpperCase();
  if (s === "PASS") return "#67c23a";
  if (s === "REJECT") return "#f56c6c";
  return "#909399";
}

function getTraceType(item: any): "success" | "danger" | "info" | "warning" | "primary" {
  const st = String(item.flowStatus ?? "");
  if (st === "10") return "info";
  if (st === "9") return "danger";
  if (st === "1") return "primary";
  const s = (item.skipType || "").toUpperCase();
  if (s === "PASS") return "success";
  if (s === "REJECT") return "danger";
  return "info";
}

/* ---------- 时间格式化 ---------- */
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

/* ---------- 选人弹窗事件回调 ---------- */
function onPickerConfirmSingle(storageId: string, extra?: { handlerName: string; handlerId: string }) {
  onUserPickerConfirm(storageId, extra?.handlerName);
}

function onPickerConfirmMultipleItems(items: { storageId: string; handlerName: string; handlerId: string }[]) {
  onUserPickerConfirmMultiple(items);
}

/** 业务单据状态信息（从注册表取，支持自定义） */
function getBizStatusInfo(status: number | string) {
  const map = bizCardMeta.value?.bizStatusMap;
  if (map) {
    return map[status] || { label: "未知", type: "info" };
  }
  return { label: "未知", type: "info" };
}
</script>

<style scoped lang="scss">
.detail-page {
  height: 100%;
  padding: 16px;
  overflow-y: auto;
  background: var(--el-bg-color-page);
}

.detail-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;

  &__left {
    display: flex;
    align-items: center;
    gap: 4px;
  }

  &__title {
    font-size: 16px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  &__right {
    display: flex;
    align-items: center;
  }
}

.mb-12 { margin-bottom: 12px; }
.ml-8 { margin-left: 8px; }
.ml-16 { margin-left: 16px; }
.text-secondary {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.card-flow { border-radius: 8px; }

.detail-tabs {
  :deep(.el-tabs__header) {
    margin-bottom: 12px;
  }
}

/* 右侧折叠面板（流程信息/审批轨迹，默认折叠） */
.flow-panels {
  background: var(--el-bg-color);
  border-radius: 8px;
  padding: 0 16px;

  :deep(.el-collapse-item__header) {
    height: 48px;
  }

  :deep(.el-collapse-item__wrap) {
    border-bottom: none;
  }

  :deep(.el-collapse-item:last-child .el-collapse-item__header) {
    border-bottom: none;
  }

  :deep(.el-collapse-item__content) {
    padding-bottom: 16px;
  }
}

.card-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.help-icon {
  margin-left: 6px;
  cursor: pointer;
  color: var(--el-text-color-secondary);
  vertical-align: middle;
  transition: color 0.2s;
}
.help-icon:hover { color: var(--el-color-primary); }

/* 操作帮助提示 */
.op-help-content {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 4px 0;
}
.op-help-group-title {
  font-size: 13px;
  font-weight: 700;
  color: #e8e8e8;
  margin-bottom: 2px;
}
.op-help-item {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-size: 12px;
  line-height: 1.6;
}
.op-help-label {
  flex-shrink: 0;
  font-weight: 700;
  color: #a0cfff;
  min-width: 5em;
}
.op-help-desc {
  color: #c8c8c8;
  font-weight: 500;
}

.card-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-title-left {
  display: flex;
  align-items: center;
}

.card-subtitle {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

/* 流程信息 */
.flow-info {
  .flow-info-row {
    display: flex;
    align-items: center;
    padding: 8px 0;
    border-bottom: 1px solid var(--el-border-color-lighter);

    &:last-child { border-bottom: none; }
  }

  .flow-info-row--next { align-items: flex-start; }

  .info-label {
    width: 80px;
    flex-shrink: 0;
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }

  .info-value {
    font-size: 13px;
    color: var(--el-text-color-primary);
  }
}

.next-node-detail {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.next-node-item {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
}

/* 并行审批标识 */
.parallel-badge {
  display: inline;
  font-size: 12px;
  font-weight: 600;
  color: #e6a23c;
  background: #fdf6ec;
  border: 1px solid #f5dab1;
  border-radius: 4px;
  padding: 0 8px;
  line-height: 22px;
  margin-left: 6px;
  white-space: nowrap;
}
.flow-info-parallel-badge { margin-left: 4px; }

/* 审批操作 */
.op-radio-group {
  margin-bottom: 12px;
  padding: 4px 0;
}

.op-section { margin-bottom: 12px; }

.op-opinion { width: 100%; }

/* 快捷短语栏 */
.op-phrase-bar {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}
.op-phrase-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
.op-phrase-tag {
  cursor: pointer;
  &.is-disabled { opacity: 0.5; cursor: not-allowed; }
  &:hover:not(.is-disabled) { opacity: 0.8; }
}

/* 下一步节点信息 */
.next-node-info {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  padding: 4px 0;
  font-size: 13px;
}
.next-node-select-row {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
}
.next-node-select { width: 200px; }
.next-node-name {
  font-weight: 600;
  color: var(--el-color-primary);
  white-space: nowrap;
}
.next-node-assignee {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.next-node-sep { color: var(--el-text-color-secondary); }

.op-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
  margin-right: 8px;
  white-space: nowrap;
}

/* 驳回预览 */
.reject-preview-line {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  line-height: 20px;
}
.reject-preview-target {
  font-size: 13px;
  color: var(--el-text-color-primary);
}
.reject-preview-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.reject-veto-text {
  font-size: 12px;
  line-height: 18px;
  color: var(--el-text-color-regular);
}
.reject-preview-alert {
  margin-top: 8px;
}
.reject-preview-alert :deep(.el-alert__title) {
  font-size: 12px;
  font-weight: normal;
  line-height: 18px;
}
.reject-preview-alert :deep(.el-alert__description) {
  font-size: 12px;
}

.user-picker-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.user-tag { font-size: 12px; }

.reduction-candidates {
  margin-top: 8px;
  padding: 8px 12px;
  background: var(--el-bg-color-page);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.reduction-title {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 4px;
}

.reduction-check {
  display: flex;
  margin-right: 16px;
}

.reduction-empty {
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.op-action {
  padding-top: 8px;
  border-top: 1px solid var(--el-border-color-lighter);

  :deep(.is-danger) {
    --el-button-bg-color: var(--el-color-danger);
    --el-button-border-color: var(--el-color-danger);
    --el-button-hover-bg-color: var(--el-color-danger-light-3);
    --el-button-hover-border-color: var(--el-color-danger-light-3);
  }
}

/* 审批轨迹 - 美化 */
.trace-timeline { padding-left: 20px; }

.trace-node {
  position: relative;
  padding-left: 24px;
  padding-bottom: 20px;

  &:last-child { padding-bottom: 0; }
}

.trace-dot {
  position: absolute;
  left: 0;
  top: 4px;
  width: 14px;
  height: 14px;
  border-radius: 50%;
  border: 2px solid;
  background: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1;
}

.trace-dot-inner {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.trace-line {
  position: absolute;
  left: 6px;
  top: 20px;
  bottom: 0;
  width: 2px;
}

.trace-content { min-height: 0; }

.trace-header {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}

.trace-node-name {
  font-weight: 600;
  font-size: 14px;
  color: var(--el-text-color-primary);
}
/* 被驳回作废的记录：灰色弱化 + 删除线，保留展示不删除 */
.trace-node-name.trace-invalid {
  color: var(--el-text-color-secondary);
  text-decoration: line-through;
  font-weight: 400;
}

.trace-meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 4px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.trace-approver {
  font-weight: 500;
  color: var(--el-text-color-regular);
}

.trace-coop { font-size: 12px; }

.trace-time {
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}

.trace-message {
  font-size: 13px;
  color: var(--el-text-color-regular);
  padding: 4px 8px;
  background: var(--el-fill-color-light);
  border-radius: 4px;
  margin-top: 4px;
}
</style>
