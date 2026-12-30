<template>
  <div class="app-container">
    <el-card shadow="never">
      <el-tabs v-model="activeTab" @tab-change="onTabChange">
        <!-- 1. 个人站内消息收件箱 -->
        <el-tab-pane label="我的消息" name="inbox">
          <div class="mb-3 flex items-center justify-between gap-2">
            <el-radio-group v-model="inboxFilter" size="small" @change="handleInboxFilterChange">
              <el-radio-button value="all">全部</el-radio-button>
              <el-radio-button value="unread">未读</el-radio-button>
              <el-radio-button value="read">已读</el-radio-button>
            </el-radio-group>
            <div class="flex items-center gap-2">
              <el-button size="small" @click="loadMessages">刷新</el-button>
              <el-button type="primary" size="small" @click="markAllRead">全部标记已读</el-button>
            </div>
          </div>

          <el-table :data="messages" border>
            <el-table-column label="标题" prop="title" width="180" />
            <el-table-column label="内容" prop="content" min-width="260" show-overflow-tooltip />
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }">
                <el-tag :type="row.isRead === 1 ? 'info' : 'danger'" size="small">
                  {{ row.isRead === 1 ? "已读" : "未读" }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="时间" prop="createTime" width="170" />
            <el-table-column label="操作" width="100">
              <template #default="{ row }">
                <el-button
                  v-if="row.isRead === 0"
                  link
                  type="primary"
                  size="small"
                  @click="markRead(row.id)"
                >
                  标记已读
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <pagination
            v-model:page="inboxQuery.current"
            v-model:limit="inboxQuery.size"
            :total="inboxTotal"
            @pagination="loadMessages"
          />
        </el-tab-pane>

        <!-- 2. 消息模板管理（仅授权管理员可见） -->
        <el-tab-pane v-if="canViewTemplates" label="消息模板" name="templates">
          <div class="mb-3 flex justify-end">
            <el-button
              v-if="canEditTemplates"
              type="primary"
              size="small"
              @click="openTemplateDialog()"
            >
              新建模板
            </el-button>
          </div>
          <el-table :data="pagedTemplates" border>
            <el-table-column label="模板编码" prop="templateCode" width="180" />
            <el-table-column label="模板名称" prop="templateName" width="160" />
            <el-table-column label="投递渠道" prop="channels" width="140" />
            <el-table-column label="标题模板" prop="titleTemplate" width="160" show-overflow-tooltip />
            <el-table-column label="内容模板" prop="contentTemplate" min-width="220" show-overflow-tooltip />
            <el-table-column label="状态" width="80" align="center">
              <template #default="{ row }">
                <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
                  {{ row.status === 1 ? "启用" : "停用" }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column v-if="canEditTemplates || canDeleteTemplates" label="操作" width="130">
              <template #default="{ row }">
                <el-button
                  v-if="canEditTemplates"
                  link
                  type="primary"
                  size="small"
                  @click="openTemplateDialog(row as SysMessageTemplate)"
                >
                  编辑
                </el-button>
                <el-popconfirm
                  v-if="canDeleteTemplates"
                  title="确定删除该消息模板吗？"
                  @confirm="deleteTemplate(row.id)"
                >
                  <template #reference>
                    <el-button link type="danger" size="small">删除</el-button>
                  </template>
                </el-popconfirm>
              </template>
            </el-table-column>
          </el-table>
          <pagination
            v-model:page="tplPageNum"
            v-model:limit="tplPageSize"
            :total="templates.length"
          />
        </el-tab-pane>

        <!-- 3. 多渠道投递记录（仅授权运维/管理员可见） -->
        <el-tab-pane v-if="canViewDeliveries" label="多渠道投递记录" name="deliveries">
          <div class="mb-3 flex items-center justify-between gap-2">
            <div class="flex items-center gap-2">
              <el-select
                v-model="deliveryQuery.status"
                placeholder="筛选投递状态"
                clearable
                style="width: 150px"
                @change="handleDeliverySearch"
              >
                <el-option label="待投递" value="PENDING" />
                <el-option label="已送达" value="SUCCESS" />
                <el-option label="已跳过" value="SKIPPED" />
                <el-option label="投递失败" value="FAILED" />
                <el-option label="死信" value="DEAD" />
              </el-select>
              <el-button type="primary" size="small" @click="handleDeliverySearch">查询</el-button>
            </div>
          </div>

          <el-table :data="deliveries" border>
            <el-table-column label="事件编码" prop="eventCode" width="175" />
            <el-table-column label="渠道" prop="channel" width="95" />
            <el-table-column label="接收人ID" prop="receiverId" width="105" />
            <el-table-column label="状态" prop="status" width="100" align="center">
              <template #default="{ row }">
                <el-tag
                  :type="
                    row.status === 'SUCCESS'
                      ? 'success'
                      : row.status === 'PENDING'
                        ? 'warning'
                        : row.status === 'SKIPPED'
                          ? 'info'
                          : 'danger'
                  "
                  size="small"
                >
                  {{ deliveryStatusLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="重试次数" prop="retryCount" width="85" align="center" />
            <el-table-column label="错误信息" prop="errorMessage" min-width="200" show-overflow-tooltip />
            <el-table-column label="创建时间" prop="createTime" width="170" />
            <el-table-column v-if="canRetryDeliveries" label="操作" width="100">
              <template #default="{ row }">
                <el-button
                  v-if="row.status === 'FAILED' || row.status === 'DEAD'"
                  link
                  type="primary"
                  size="small"
                  @click="retry(row.id)"
                >
                  补偿重发
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <pagination
            v-model:page="deliveryQuery.current"
            v-model:limit="deliveryQuery.size"
            :total="deliveryTotal"
            @pagination="loadDeliveries"
          />
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 消息模板编辑弹窗 -->
    <el-dialog
      v-model="tplDialogVisible"
      :title="tplForm.id ? '编辑消息模板' : '新建消息模板'"
      width="620px"
    >
      <el-form ref="tplFormRef" :model="tplForm" :rules="tplRules" label-width="100px">
        <el-form-item label="模板编码" prop="templateCode">
          <el-input v-model="tplForm.templateCode" placeholder="如 ORDER_APPROVED" />
        </el-form-item>
        <el-form-item label="模板名称" prop="templateName">
          <el-input v-model="tplForm.templateName" placeholder="如 订单审批通过通知" />
        </el-form-item>
        <el-form-item label="投递渠道" prop="channels">
          <el-input v-model="tplForm.channels" placeholder="逗号分隔，如 IN_APP,SSE,EMAIL" />
        </el-form-item>
        <el-form-item label="SSE 主题">
          <el-input v-model="tplForm.sseTopic" placeholder="可选，默认 system-message" />
        </el-form-item>
        <el-form-item label="标题模板" prop="titleTemplate">
          <el-input v-model="tplForm.titleTemplate" placeholder="支持 ${var} 占位符" />
        </el-form-item>
        <el-form-item label="内容模板" prop="contentTemplate">
          <el-input
            v-model="tplForm.contentTemplate"
            type="textarea"
            :rows="4"
            placeholder="支持 ${var} 占位符"
          />
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="tplForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="tplDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveTemplate">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from "vue";
import { ElMessage, type FormInstance, type FormRules } from "element-plus";
import { useUserStore } from "@/stores";
import { ROLE_ROOT } from "@/constants";
import type { IdType } from "@/api/file/types";
import {
  MessageCenterAPI,
  type SysMessage,
  type SysMessageDelivery,
  type SysMessageTemplate,
} from "@/api/message";

const userStore = useUserStore();

function hasPermission(perm: string): boolean {
  const { roles, perms } = userStore.userInfo;
  if (roles?.includes(ROLE_ROOT)) return true;
  return Boolean(perms?.includes(perm) || perms?.includes("*:*:*"));
}

const canViewTemplates = computed(() => hasPermission("sys:message:template:list"));
const canEditTemplates = computed(
  () => hasPermission("sys:message:template:create") || hasPermission("sys:message:template:update")
);
const canDeleteTemplates = computed(() => hasPermission("sys:message:template:delete"));
const canViewDeliveries = computed(() => hasPermission("sys:message:delivery:list"));
const canRetryDeliveries = computed(() => hasPermission("sys:message:delivery:retry"));

const activeTab = ref("inbox");

const inboxFilter = ref<"all" | "unread" | "read">("all");
const inboxQuery = ref({ current: 1, size: 20 });
const inboxTotal = ref(0);
const messages = ref<SysMessage[]>([]);

const templates = ref<SysMessageTemplate[]>([]);
const tplPageNum = ref(1);
const tplPageSize = ref(10);
const pagedTemplates = computed(() => {
  const start = (tplPageNum.value - 1) * tplPageSize.value;
  return templates.value.slice(start, start + tplPageSize.value);
});

const DELIVERY_STATUS_LABELS: Record<string, string> = {
  PENDING: "待投递",
  SUCCESS: "已送达",
  SKIPPED: "已跳过",
  FAILED: "投递失败",
  DEAD: "死信",
};
function deliveryStatusLabel(status?: string): string {
  return (status && DELIVERY_STATUS_LABELS[status]) || status || "-";
}
const tplDialogVisible = ref(false);
const tplFormRef = ref<FormInstance>();
const tplForm = ref<SysMessageTemplate>({
  templateCode: "",
  templateName: "",
  channels: "IN_APP,SSE",
  titleTemplate: "",
  contentTemplate: "",
  sseTopic: "",
  status: 1,
});
const tplRules: FormRules = {
  templateCode: [
    { required: true, message: "请输入模板编码", trigger: "blur" },
    { pattern: /^[A-Za-z0-9_-]+$/, message: "仅允许字母、数字、下划线和中划线", trigger: "blur" },
  ],
  templateName: [{ required: true, message: "请输入模板名称", trigger: "blur" }],
  channels: [{ required: true, message: "请输入投递渠道", trigger: "blur" }],
  titleTemplate: [{ required: true, message: "请输入标题模板", trigger: "blur" }],
  contentTemplate: [{ required: true, message: "请输入内容模板", trigger: "blur" }],
};

const deliveryQuery = ref({ status: "", current: 1, size: 20 });
const deliveryTotal = ref(0);
const deliveries = ref<SysMessageDelivery[]>([]);

function notifyUnreadBadgeChanged() {
  window.dispatchEvent(new CustomEvent("sk:message-unread-changed"));
}

async function loadMessages() {
  const isRead = inboxFilter.value === "unread" ? 0 : inboxFilter.value === "read" ? 1 : undefined;
  const res = await MessageCenterAPI.listMessages({
    current: inboxQuery.value.current,
    size: inboxQuery.value.size,
    isRead,
  });
  messages.value = res.records;
  inboxTotal.value = Number(res.total) || 0;
}

async function loadTemplates() {
  if (!canViewTemplates.value) return;
  templates.value = await MessageCenterAPI.listTemplates();
}

async function loadDeliveries() {
  if (!canViewDeliveries.value) return;
  const res = await MessageCenterAPI.listDeliveries({
    status: deliveryQuery.value.status || undefined,
    current: deliveryQuery.value.current,
    size: deliveryQuery.value.size,
  });
  deliveries.value = res.records;
  deliveryTotal.value = Number(res.total) || 0;
}

function handleInboxFilterChange() {
  inboxQuery.value.current = 1;
  loadMessages();
}

function handleDeliverySearch() {
  deliveryQuery.value.current = 1;
  loadDeliveries();
}

function onTabChange(name: string | number) {
  if (name === "inbox") loadMessages();
  else if (name === "templates") loadTemplates();
  else if (name === "deliveries") loadDeliveries();
}

async function markRead(id: IdType) {
  await MessageCenterAPI.markRead([id]);
  ElMessage.success("已标记已读");
  notifyUnreadBadgeChanged();
  await loadMessages();
}

async function markAllRead() {
  await MessageCenterAPI.markAllRead();
  ElMessage.success("已全部标记为已读");
  notifyUnreadBadgeChanged();
  await loadMessages();
}

function openTemplateDialog(row?: SysMessageTemplate) {
  tplForm.value = row
    ? { ...row, status: row.status ?? 1 }
    : {
        templateCode: "",
        templateName: "",
        channels: "IN_APP,SSE",
        titleTemplate: "",
        contentTemplate: "",
        sseTopic: "",
        status: 1,
      };
  tplDialogVisible.value = true;
}

async function saveTemplate() {
  if (tplFormRef.value) {
    const valid = await tplFormRef.value.validate().catch(() => false);
    if (!valid) return;
  }
  await MessageCenterAPI.saveTemplate(tplForm.value);
  ElMessage.success("保存成功");
  tplDialogVisible.value = false;
  await loadTemplates();
}

async function deleteTemplate(id?: IdType) {
  if (!id) return;
  await MessageCenterAPI.deleteTemplate(id);
  ElMessage.success("已删除");
  await loadTemplates();
}

async function retry(id: IdType) {
  const ok = await MessageCenterAPI.retryDelivery(id);
  ElMessage[ok ? "success" : "warning"](ok ? "重发成功" : "重发仍失败");
  await loadDeliveries();
}

// 初始仅加载“我的消息”，按权限与页签切换按需加载管理员页签，严禁触发普通用户 403
onMounted(loadMessages);
</script>
