<template>
  <div class="page-container">
    <el-card class="page-search" shadow="never">
      <el-form ref="queryFormRef" :model="params" :inline="true">
        <el-form-item label="关键字" prop="keywords">
          <el-input
            v-model="params.keywords"
            placeholder="请输入配置键\配置名称"
            clearable
            @keyup.enter="handleQuery"
          />
        </el-form-item>

        <el-form-item>
          <el-button type="primary" @click="handleQuery">搜索</el-button>
          <el-button @click="handleResetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card ref="tableWrapperRef" class="page-content" :class="{ 'page-content--empty': !list.length }" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-button v-hasPerm="['sys:config:create']" type="primary" @click="openDialog()">
            新增
          </el-button>
          <el-button v-hasPerm="['sys:config:refresh']" type="warning" @click="refreshCache">
            刷新缓存
          </el-button>
        </div>
        <div class="page-toolbar__right">
          <el-tooltip content="刷新" placement="top">
            <el-button class="page-icon-btn" @click="handleQuery">
              <el-icon><Refresh /></el-icon>
            </el-button>
          </el-tooltip>
          <el-tooltip content="全屏" placement="top">
            <el-button class="page-icon-btn" @click="toggleFullscreen">
              <el-icon><FullScreen /></el-icon>
            </el-button>
          </el-tooltip>
        </div>
      </div>

      <div class="page-table-wrapper">
        <el-table
          ref="dataTableRef"
          v-loading="loading"
          :data="list"
          class="page-table"
          max-height="100%"
          highlight-current-row
          border
          @selection-change="handleSelectionChange"
        >
          <el-table-column type="index" label="序号" width="60" align="center" />
          <el-table-column key="configName" label="配置名称" prop="configName" min-width="180" show-overflow-tooltip />
          <el-table-column key="configKey" label="配置键" prop="configKey" min-width="220" show-overflow-tooltip />
          <el-table-column key="configValue" label="配置值" min-width="130">
            <template #default="{ row }">
              <div v-if="isBooleanValue(row.configValue)" class="flex items-center gap-2">
                <el-switch
                  :model-value="toBoolean(row.configValue)"
                  :disabled="!canUpdateConfig || switchingId === row.id"
                  :loading="switchingId === row.id"
                  inline-prompt
                  active-text="开启"
                  inactive-text="关闭"
                  @change="(val: string | number | boolean) => handleToggleBooleanConfig(row, Boolean(val))"
                />
                <span class="text-xs text-gray-400">{{ row.configValue }}</span>
              </div>
              <span v-else>{{ row.configValue }}</span>
            </template>
          </el-table-column>
          <el-table-column key="remark" label="描述" prop="remark" min-width="240" show-overflow-tooltip />
          <el-table-column fixed="right" label="操作" width="130" align="center">
            <template #default="scope">
              <el-button
                v-hasPerm="['sys:config:update']"
                type="primary"
                size="small"
                class="ta-btn"
                @click="openDialog(scope.row.id)"
              >
                编辑
              </el-button>
              <el-button
                v-hasPerm="['sys:config:delete']"
                type="danger"
                size="small"
                class="ta-btn"
                @click="handleDelete(scope.row.id)"
              >
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <pagination
        v-model:total="total"
        v-model:page="params.pageNum"
        v-model:limit="params.pageSize"
        @pagination="fetchData"
      />
    </el-card>

    <el-dialog
      v-model="dialogState.visible"
      :title="dialogState.title"
      width="540px"
      @close="closeDialog"
    >
      <el-form
        ref="dataFormRef"
        :model="formData"
        :rules="rules"
        label-suffix=":"
        label-width="100px"
      >
        <el-form-item label="配置名称" prop="configName">
          <el-input v-model="formData.configName" placeholder="请输入配置名称" :maxlength="50" />
        </el-form-item>
        <el-form-item label="配置键" prop="configKey">
          <el-input v-model="formData.configKey" placeholder="请输入配置键" :maxlength="50" />
        </el-form-item>
        <el-form-item label="配置值" prop="configValue">
          <div v-if="isBooleanValue(formData.configValue)" class="flex w-full items-center gap-3">
            <el-switch
              :model-value="toBoolean(formData.configValue)"
              inline-prompt
              active-text="开启"
              inactive-text="关闭"
              @change="(val: string | number | boolean) => (formData.configValue = String(Boolean(val)))"
            />
            <el-input v-model="formData.configValue" placeholder="true / false" :maxlength="100" />
          </div>
          <el-input v-else v-model="formData.configValue" placeholder="请输入配置值" :maxlength="100" />
        </el-form-item>
        <el-form-item label="描述" prop="remark">
          <el-input
            v-model="formData.remark"
            :rows="4"
            :maxlength="200"
            show-word-limit
            type="textarea"
            placeholder="请输入描述"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="closeDialog">取消</el-button>
        <el-button type="primary" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { Refresh, FullScreen } from "@element-plus/icons-vue";

import ConfigAPI from "@/api/system/config";
import type { ConfigItem, ConfigForm, ConfigQueryParams } from "@/api/system/config";
import { usePageTable } from "@/composables";
import { useUserStore } from "@/stores/user";
import { useSettingsStore } from "@/stores/settings";

defineOptions({
  name: "Config",
  inheritAttrs: false,
});

const userStore = useUserStore();
const settingsStore = useSettingsStore();
const canUpdateConfig = computed(() => {
  const roles = userStore.userInfo?.roles ?? [];
  const perms = userStore.userInfo?.perms ?? [];
  return roles.includes("ROOT") || perms.includes("sys:config:update");
});

const tableWrapperRef = ref<HTMLElement | null>(null);
const { toggle: toggleFullscreen } = useFullscreen(tableWrapperRef);

const queryFormRef = ref<FormInstance>();
const dataFormRef = ref<FormInstance>();
const switchingId = ref<string | null>(null);

/** 分页表格数据管理 */
const { loading, list, total, params, fetchData, handleQuery, handleResetQuery } = usePageTable<
  ConfigItem,
  ConfigQueryParams
>({
  initialParams: { pageNum: 1, pageSize: 10, keywords: "" },
  request: ConfigAPI.getPage,
  onBeforeReset: () => queryFormRef.value?.resetFields(),
});

const dialogState = reactive({ title: "", visible: false });

const formData = reactive<ConfigForm>({
  id: undefined,
  configName: "",
  configKey: "",
  configValue: "",
  remark: "",
});

const rules: FormRules = {
  configName: [{ required: true, message: "请输入系统配置名称", trigger: "blur" }],
  configKey: [{ required: true, message: "请输入系统配置编码", trigger: "blur" }],
  configValue: [{ required: true, message: "请输入系统配置值", trigger: "blur" }],
};

function isBooleanValue(val?: string): boolean {
  if (val == null) return false;
  const s = String(val).trim().toLowerCase();
  return s === "true" || s === "false";
}

function toBoolean(val?: string): boolean {
  return String(val ?? "").trim().toLowerCase() === "true";
}

/** 布尔开关类系统配置支持在列表内一键切换并立即同步缓存 */
async function handleToggleBooleanConfig(row: ConfigItem, nextVal: boolean): Promise<void> {
  if (!row.id) return;
  switchingId.value = row.id;
  try {
    await ConfigAPI.update(row.id, {
      id: row.id,
      configName: row.configName,
      configKey: row.configKey,
      configValue: String(nextVal),
      remark: row.remark,
    });
    row.configValue = String(nextVal);
    ElMessage.success(`「${row.configName || row.configKey}」已${nextVal ? "开启" : "关闭"}`);
    void settingsStore.loadSystemWatermarkConfig();
  } finally {
    switchingId.value = null;
  }
}

function handleSelectionChange(selection: ConfigItem[]): void {
  void selection;
}

/**
 * 打开新增/编辑系统配置弹窗
 */
async function openDialog(id?: string): Promise<void> {
  dialogState.visible = true;
  if (id) {
    dialogState.title = "修改系统配置";
    const data = await ConfigAPI.getFormData(id);
    Object.assign(formData, data);
  } else {
    dialogState.title = "新增系统配置";
    formData.id = undefined;
  }
}

// 刷新缓存。
const refreshCache = useDebounceFn(async () => {
  await ConfigAPI.refreshCache();
  void settingsStore.loadSystemWatermarkConfig();
  ElMessage.success("刷新成功");
}, 1000);

/**
 * 校验并提交系统配置表单
 */
async function handleSubmit(): Promise<void> {
  const valid = await dataFormRef.value?.validate().catch(() => false);
  if (!valid) return;

  loading.value = true;
  try {
    const id = formData.id;
    if (id) {
      await ConfigAPI.update(id, formData);
      ElMessage.success("修改成功");
    } else {
      await ConfigAPI.create(formData);
      ElMessage.success("新增成功");
    }
    closeDialog();
    handleResetQuery();
    void settingsStore.loadSystemWatermarkConfig();
  } finally {
    loading.value = false;
  }
}

/**
 * 关闭弹窗并重置表单
 */
function closeDialog(): void {
  dialogState.visible = false;
  dataFormRef.value?.resetFields();
  dataFormRef.value?.clearValidate();
  formData.id = undefined;
}

/**
 * 删除系统配置
 */
async function handleDelete(id: string): Promise<void> {
  await ElMessageBox.confirm("确认删除该项配置?", "警告", {
    confirmButtonText: "确定",
    cancelButtonText: "取消",
    type: "warning",
  });
  loading.value = true;
  try {
    await ConfigAPI.deleteById(id);
    ElMessage.success("删除成功");
    handleResetQuery();
    void settingsStore.loadSystemWatermarkConfig();
  } finally {
    loading.value = false;
  }
}

onMounted(() => {
  handleQuery();
});
</script>
