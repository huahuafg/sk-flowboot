<template>
  <div class="start">
    <!-- 现代化页签 -->
    <div class="modern-tabs-wrapper">
      <div class="modern-tabs">
        <div
          v-for="item in tabsList"
          :key="item.name"
          class="modern-tab-item"
          :class="{ 'is-active': tabsValue === item.name }"
          @click="tabsValue = item.name"
        >
          <svg class="tab-icon" viewBox="0 0 24 24"><path :d="item.iconPath" fill="currentColor"/></svg>
          <span class="tab-label">{{ item.label }}</span>
        </div>
      </div>
    </div>

    <!-- 基础设置 -->
    <div v-show="tabsValue === '1'" class="tabPane">
      <wf-form ref="formRef" class="startForm" :model="form" label-width="110px" :disabled="disabled">
        <div class="base-settings-section">
          <div class="base-settings-content">
            <slot name="form-item-task-name" :model="form" field="nodeCode">
              <wf-form-item :label="t('node.codeLabel')">
                <wf-input v-model="form.nodeCode" :disabled="disabled"></wf-input>
              </wf-form-item>
            </slot>
            <slot name="form-item-task-name" :model="form" field="nodeName">
              <wf-form-item :label="t('node.nameLabel')">
                <wf-input ref="nodeInput" v-model="form.nodeName" :disabled="disabled" @change="nodeNameChange"></wf-input>
              </wf-form-item>
            </slot>
            <!-- 自定义扩展点：消费方可注入额外表单项（透出 { form, disabled }） -->
            <slot name="node-form-extra" :form="form" :disabled="disabled" />
          </div>
        </div>
      </wf-form>
    </div>

    <!-- 办理人设置 -->
    <div v-show="tabsValue === '2'" class="tabPane tabPane-full">
      <div class="section-card section-blue">
        <div class="section-card-body">
          <div style="margin-bottom: 10px; padding: 8px 12px; border-radius: 6px; background: #f0f9eb; color: #529b2e; font-size: 12px; line-height: 1.6;">
            发起权限说明：支持多选<strong>角色、部门、用户或部门角色</strong>（满足任一条件即可发起）；<strong>不配置任何项或选择「全部人员 (all:ALL)」</strong>即允许系统全部角色/人员发起。
          </div>
          <wf-table
:data="permissionRows" style="width: 100%;" class="inputGroup handler-table-mobile"
              :table-layout="isMobile ? 'fixed' : 'auto'"
          >
            <wf-table-column prop="storageId" :label="t('between.handlerStorageId')" :width="isMobile ? undefined : 250">
              <template #default="scope">
                <wf-form-item prop="storageId">
                  <wf-input v-model="scope.row.storageId" style="width: 100%;" @blur="event => inputBlur(event, scope.$index)"></wf-input>
                </wf-form-item>
              </template>
            </wf-table-column>
            <wf-table-column prop="handlerName" :label="t('between.handlerName')"></wf-table-column>
            <wf-table-column v-if="!disabled" :label="t('common.operation')" :width="isMobile ? undefined : 65" align="center">
              <template #default="scope">
                <wf-button v-if="!disabled" link size="small" type="danger" @click="delPermission(scope.$index)"><svg-icon icon-class="ep:delete"/></wf-button>
              </template>
            </wf-table-column>
          </wf-table>
          <div class="action-buttons">
            <wf-button v-if="!disabled" class="add-row-btn" @click="setAllowAll">允许全部角色发起</wf-button>
            <wf-button v-if="!disabled" class="add-row-btn" @click="addPermission">{{ t('between.addRowHandler') }}</wf-button>
            <wf-button v-if="!disabled" class="add-row-btn add-row-btn-secondary" @click="initUser">{{ t('between.selectHandler') }}</wf-button>
          </div>
        </div>
      </div>
    </div>

    <!-- 监听器 -->
    <div v-show="tabsValue === '3'" class="tabPane tabPane-full">
        <div class="section-card section-purple">
          <div class="section-card-body">
          <slot name="form-item-task-listenerType" :model="form" field="listenerType">
            <wf-table :data="form.listenerRows" style="width: 100%">
              <wf-table-column prop="listenerType" :label="t('common.type')" :width="isMobile ? 60 : 160">
                <template #default="scope">
                  <wf-form-item :prop="'listenerRows.' + scope.$index + '.listenerType'">
                    <wf-select v-model="scope.row.listenerType" :placeholder="t('common.pleaseSelect')">
                      <wf-option :label="t('start.listenerStart')" value="start"></wf-option>
                      <wf-option :label="t('start.listenerAssignment')" value="assignment"></wf-option>
                      <wf-option :label="t('start.listenerFinish')" value="finish"></wf-option>
                      <wf-option :label="t('start.listenerCreate')" value="create"></wf-option>
                    </wf-select>
                  </wf-form-item>
                </template>
              </wf-table-column>
              <wf-table-column prop="listenerPath" :label="t('start.listenerPath')">
                <template #default="scope">
                  <wf-form-item :prop="'listenerRows.' + scope.$index + '.listenerPath'">
                    <wf-input v-model="scope.row.listenerPath" :placeholder="t('common.pleaseInput')"></wf-input>
                  </wf-form-item>
                </template>
              </wf-table-column>
              <wf-table-column v-if="!disabled" :label="t('common.operation')" width="65" align="center">
                <template #default="scope">
                  <wf-button link size="small" type="danger" @click="handleDeleteRow(scope.$index)"><svg-icon icon-class="ep:delete"/></wf-button>
                </template>
              </wf-table-column>
            </wf-table>
          </slot>
          <div class="action-buttons">
            <wf-button v-if="!disabled" class="add-row-btn" @click="handleAddRow">{{ t('common.addRow') }}</wf-button>
          </div>
        </div>
      </div>
    </div>
  </div>

  <!-- 选择用户弹窗 -->
  <wf-dialog
v-if="userVisible" v-model="userVisible" :title="t('between.userSelectTitle')" :width="isMobile ? '96%' : '80%'" append-to-body
    class="person-select-dialog" :class="{ 'mobile-user-dialog': isMobile }"
  >
    <selectUser v-model:select-user="form.permissionFlag" v-model:user-visible="userVisible" :permission-rows="permissionRows" @handle-user-select="handleUserSelect"></selectUser>
  </wf-dialog>
</template>

<script setup lang="ts">
// @ts-nocheck warm-flow design tool third-party source code: only type check is skipped, runtime logic is unchanged (host type check strategy)
import { computed, getCurrentInstance, ref, watch } from 'vue';
import { useI18n } from '@wf/i18n';
import selectUser from "./selectUser.vue";
import {handlerFeedback} from "@wf/api/flow/definition";

defineOptions({ name: 'Start' });

const { t } = useI18n();

interface StartProps {
  /** 节点表单数据（v-model） */
  modelValue?: Record<string, any>;
  /** 是否只读 */
  disabled?: boolean;
}
const props = withDefaults(defineProps<StartProps>(), {
  modelValue: () => ({}),
  disabled: false,
});

// Tab 图标（单路径 SVG，viewBox 0 0 24 24，跟随 tab 文字色 currentColor）
const TAB_ICONS = {
  base: 'M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z',
  handler: 'M16 11c1.66 0 2.99-1.34 2.99-3S17.66 5 16 5s-3 1.34-3 3 1.34 3 3 3zm-8 0c1.66 0 2.99-1.34 2.99-3S9.66 5 8 5 5 6.34 5 8s1.34 3 3 3zm0 2c-2.33 0-7 1.17-7 3.5V19h14v-2.5c0-2.33-4.67-3.5-7-3.5zm8 0c-.29 0-.62.02-.97.05 1.16.84 1.97 1.97 1.97 3.45V19h6v-2.5c0-2.33-4.67-3.5-7-3.5z',
  listener: 'M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z',
};
const tabsList = computed(() => [
  { name: "1", label: t('start.tabBase'), iconPath: TAB_ICONS.base },
  { name: "2", label: t('between.tabHandler'), iconPath: TAB_ICONS.handler },
  { name: "3", label: t('start.tabListener'), iconPath: TAB_ICONS.listener }
]);

const tabsValue = ref("1");
const form = ref<Record<string, any>>(props.modelValue);
const emit = defineEmits<{ (e: 'change', value: any): void }>();
const userVisible = ref(false);
const permissionRows = ref<any[]>([]); // 办理人表格

// 移动端/平板检测（与 between / baseInfo 统一）
const isMobile = computed(() => {
  if (typeof window === 'undefined') return false;
  return window.innerWidth <= 768;
});
const { proxy } = getCurrentInstance()!;

watch(() => form, n => {
  if (n) {
    emit('change', n)
  }
},{ deep: true });

function nodeNameChange() {
  proxy.$refs.nodeInput.focus();
}

if (form.value.listenerType) {
  const listenerTypes = form.value.listenerType.split(",");
  const listenerPaths = form.value.listenerPath.split("@@");
  form.value.listenerRows = listenerTypes.map((type, index) => ({
    listenerType: type,
    listenerPath: listenerPaths[index]
  }));
}

/** 初始化办理人数据 */
function getPermissionFlag() {
  const pf = form.value.permissionFlag;
  form.value.permissionFlag = (typeof pf === 'string' && pf) ? pf.split("@@") : (Array.isArray(pf) ? pf : []);
  if (form.value.listenerType && typeof form.value.listenerType === 'string') {
    const listenerTypes = form.value.listenerType.split(",");
    const lp = form.value.listenerPath;
    const listenerPaths = (typeof lp === 'string' && lp) ? lp.split("@@") : [];
    form.value.listenerRows = listenerTypes.map((type, index) => ({
      listenerType: type,
      listenerPath: listenerPaths[index]
    }));
  }
}
getPermissionFlag();

/** 办理人权限名称回显 */
async function getHandlerFeedback() {
  if (form.value.permissionFlag) {
    const permissionFlag = form.value.permissionFlag;
    handlerFeedback({storageIds: permissionFlag}).then(response => {
      if (response.code === 200 && response.data) {
        permissionRows.value = response.data;
      }
    });
  }
}

// 切换办理人页签时加载回显
watch(tabsValue, (val) => {
  if (val === '2') {
    getHandlerFeedback();
  }
});

// 删除办理人
function delPermission(index: number) {
  form.value.permissionFlag.splice(index, 1);
  permissionRows.value.splice(index, 1);
}
// 添加办理人
function addPermission() {
  form.value.permissionFlag.push("");
  permissionRows.value.push({ storageId: "", handlerName: "" });
}
// 一键设为允许全部角色/用户发起
function setAllowAll() {
  form.value.permissionFlag = ["all:ALL"];
  permissionRows.value = [{ storageId: "all:ALL", handlerName: "全部人员（允许所有角色）" }];
}
// 办理人手动输入，失焦获取权限名称
function inputBlur(event: any, index: number) {
  form.value.permissionFlag[index] = event.target.value;
  getHandlerFeedback();
}

// 打开用户选择弹窗
function initUser() {
  userVisible.value = true;
}

// 获取选中用户数据
function handleUserSelect(checkedItemList: any[]) {
  form.value.permissionFlag = checkedItemList.map(e => {
    return e.storageId;
  }).filter(n => n);

  // 办理人表格展示
  permissionRows.value = checkedItemList;
}

// 增加行
function handleAddRow() {
  form.value.listenerRows.push({ listenerType: '', listenerPath: '' });
}

// 删除行
function handleDeleteRow(index: number) {
  form.value.listenerRows.splice(index, 1);
}
</script>

<style scoped lang="scss">
@import '@wf/assets/styles/_common.scss';

.start { width: 100%; html.dark & { background: var(--wf-bg-color); border-radius: var(--wf-radius-lg); } }
.startForm { border-top: 0; width: 100%; }

/* 引入公共样式：现代化页签 + 基础配置卡片 + 监听器卡片 */
@include modern-tabs;
@include base-settings-card;
@include section-card;
@include responsive-adaption;

/* 紫色主题 - 监听器（扁平：保留紫色标题/图标做语义，去卡片底/边框/渐变头） */
.section-purple {
  .section-purple-header {
    background: transparent;
    border-bottom-color: var(--wf-border-lighter);
    html.dark & { background: transparent; border-bottom-color: var(--wf-border-color); }
  }
  .section-purple-icon { color: #8960dc; }
  .section-purple-title { color: #8960dc; }
}

/* 增加行按钮：虚线主色（与 baseInfo / between 统一） */
.action-buttons {
  margin-top: 12px;
}
.add-row-btn {
  width: 100%;
  border: 1.5px dashed var(--wf-primary) !important;
  color: var(--wf-primary) !important;
  background: transparent !important;
  border-radius: 10px;
  transition: all 0.3s ease;
  height: 40px;
  letter-spacing: 2px;
  font-weight: 500;
  display: flex;
  align-items: center;
  justify-content: center;

  &:hover {
    background: var(--wf-primary-light) !important;
    border-style: solid !important;
    border-color: var(--wf-primary) !important;
    box-shadow: var(--wf-shadow-primary);
  }
}

/* 表格内表单左对齐 */
:deep(.el-table .el-form-item) {
  margin-bottom: 0;
  .el-form-item__label {
    display: none !important; width: 0 !important; min-width: 0 !important;
    padding-right: 0 !important; overflow: hidden !important; visibility: hidden !important;
    height: 0 !important;
  }
  .el-form-item__content {
    display: block !important; margin-left: 0 !important;
  }
}
:deep(.listenerItem) .el-table .el-form-item { margin-bottom: 0; }
</style>