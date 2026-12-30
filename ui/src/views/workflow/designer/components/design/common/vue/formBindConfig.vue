<template>
  <wf-form :model="form" label-width="130px" size="small" :disabled="disabled">
    <wf-form-item label="主表" prop="mainTable" :rules="mainTableRule">
      <ElAutocomplete
        v-model="form.mainTable"
        :fetch-suggestions="queryTables"
        value-key="tableName"
        :trigger-on-focus="true"
        clearable
        :disabled="disabled"
        placeholder="输入关键字过滤，或直接手填表名"
        style="width: 60%"
        @select="handleMainTableSelect"
        @change="handleMainTableChange"
      >
        <template #default="{ item }">
          <span>{{ item.tableName }}</span>
          <span v-if="item.remark" class="sug-remark">{{ item.remark }}</span>
        </template>
      </ElAutocomplete>
      <wf-button v-if="!disabled" size="small" type="primary" class="ml8" :loading="importing" @click="importFields">
        {{ t('formBind.importColumns') }}
      </wf-button>
      <div class="hint">{{ t('formBind.mainTableRequired') }}</div>
    </wf-form-item>

    <wf-form-item label="业务类型标识" prop="bizType">
      <el-input
        v-model="form.bizType"
        clearable
        :disabled="disabled"
        placeholder="选填，一表多流程时用于业务路由"
        style="width: 60%"
      />
      <div class="hint">同一张主表绑定多条流程时必配（如 reimbursement_major），业务发起时按此标识路由；一表一流程留空即可</div>
    </wf-form-item>

    <wf-form-item label="状态字段" prop="statusField">
      <ElAutocomplete
        v-model="form.statusField"
        :fetch-suggestions="queryFieldSuggestions"
        value-key="value"
        :trigger-on-focus="true"
        clearable
        :disabled="disabled"
        placeholder="选择或直接手填（表.列）"
        style="width: 60%"
      />
      <div class="hint">{{ t('formBind.statusFieldTip') }}</div>
    </wf-form-item>

    <wf-form-item label="审批结果字段" prop="messageField">
      <ElAutocomplete
        v-model="form.messageField"
        :fetch-suggestions="queryFieldSuggestions"
        value-key="value"
        :trigger-on-focus="true"
        clearable
        :disabled="disabled"
        placeholder="选择或直接手填（表.列）"
        style="width: 60%"
      />
    </wf-form-item>

    <wf-form-item label="流程实例ID字段" prop="flowInstanceField">
      <ElAutocomplete
        v-model="form.flowInstanceField"
        :fetch-suggestions="queryFieldSuggestions"
        value-key="value"
        :trigger-on-focus="true"
        clearable
        :disabled="disabled"
        placeholder="选择或直接手填（表.列）"
        style="width: 60%"
      />
    </wf-form-item>

    <wf-form-item label="字段清单" prop="fields">
      <div class="field-list">
        <wf-table :data="form.fields" size="small" border style="width: 100%">
          <wf-table-column prop="fieldKey" :label="t('formBind.colKey')" min-width="200">
            <template #default="{ row }">
              <span class="key-text">{{ row.fieldKey }}</span>
            </template>
          </wf-table-column>
          <wf-table-column prop="label" :label="t('formBind.colLabel')" min-width="140">
            <template #default="{ row }">
              <wf-input v-model="row.label" :disabled="disabled" size="small" />
            </template>
          </wf-table-column>
          <wf-table-column prop="columnType" :label="t('formBind.colType')" width="110">
            <template #default="{ row }">
              <span class="type-text">{{ row.columnType }}</span>
            </template>
          </wf-table-column>
          <wf-table-column prop="columnComment" :label="t('formBind.colComment')" min-width="160">
            <template #default="{ row }">
              <wf-input v-model="row.columnComment" :disabled="disabled" size="small" />
            </template>
          </wf-table-column>
          <wf-table-column width="70" align="center">
            <template #default="{ $index }">
              <wf-button v-if="!disabled" link size="small" type="danger" @click="removeField($index)">
                <svg-icon icon-class="ep:delete" />
              </wf-button>
            </template>
          </wf-table-column>
          <template #empty>
            <div class="empty-tip">{{ t('formBind.fieldsEmpty') }}</div>
          </template>
        </wf-table>
        <div class="field-actions">
          <wf-button v-if="!disabled" size="small" @click="addFieldDialog = true">{{ t('formBind.addCustomField') }}</wf-button>
        </div>
      </div>
    </wf-form-item>

    <!-- 保存按钮已合并到设计器顶部「保存」（随流程一并落库）；重新加载在顶部工具栏 -->

    <!-- 添加自定义字段 -->
    <wf-dialog v-model="addFieldDialog" :title="t('formBind.addCustomField')" :width="isMobile ? '92%' : '60%'" append-to-body>
      <wf-form :model="customField" label-width="90px" size="small">
        <wf-form-item :label="t('formBind.fieldTable')" required>
          <wf-input v-model="customField.tableName" :placeholder="t('formBind.fieldTablePlaceholder')" />
        </wf-form-item>
        <wf-form-item :label="t('formBind.fieldColumn')" required>
          <wf-input v-model="customField.columnName" :placeholder="t('formBind.fieldColumnPlaceholder')" />
        </wf-form-item>
        <wf-form-item :label="t('formBind.colLabel')">
          <wf-input v-model="customField.label" />
        </wf-form-item>
        <wf-form-item :label="t('formBind.colType')">
          <wf-input v-model="customField.columnType" placeholder="varchar/int/decimal/date/datetime/text" />
        </wf-form-item>
      </wf-form>
      <template #footer>
        <wf-button @click="addFieldDialog = false">{{ t('common.cancel') }}</wf-button>
        <wf-button type="primary" @click="confirmAddField">{{ t('common.confirm') }}</wf-button>
      </template>
    </wf-dialog>
  </wf-form>
</template>

<script setup lang="ts">
// @ts-nocheck warm-flow design tool third-party source code: only type check is skipped, runtime logic is unchanged (host type check strategy)
import { computed, onMounted, reactive, ref, watch } from "vue";
import { ElAutocomplete } from "element-plus";
import { getFlowTables, getFlowColumns, getFlowConfig, saveFlowConfig } from "@/api/workflow";
import { ElMessage } from "element-plus";
import { useI18n } from '@wf/i18n';

defineOptions({ name: 'FormBindConfig', components: { ElAutocomplete } });

const { t } = useI18n();

interface Props {
  /** 流程编码（必须已存在，未配置时为空表） */
  flowCode?: string;
  /** 是否只读 */
  disabled?: boolean;
}
const props = withDefaults(defineProps<Props>(), { flowCode: "", disabled: false });

const isMobile = ref(false);
function checkMobile() { isMobile.value = window.innerWidth <= 768; }
onMounted(() => { checkMobile(); window.addEventListener('resize', checkMobile); });

// flowCode 变化（含编辑态异步加载、新流程后填）时重新加载绑定配置
watch(() => props.flowCode, (val) => {
  if (val) reload();
}, { immediate: true });

const form = reactive({
  mainTable: "",
  bizType: "",
  statusField: "",
  messageField: "",
  flowInstanceField: "",
  fields: [] as any[],
});

const tableList = ref<any[]>([]);
const importing = ref(false);
const saving = ref(false);
const addFieldDialog = ref(false);
const customField = reactive({ tableName: "", columnName: "", label: "", columnType: "" });

const mainTableRule = computed(() => [
  { required: true, message: t('formBind.mainTableRequired'), trigger: "change" },
]);

/** 通用列（状态/结果/实例ID）可从当前字段清单中选择 */
const commonFieldOptions = computed(() => form.fields.map(f => f.fieldKey));

/** 宿主拦截器已剥壳返回 data 本体；此处兼容两种形态，取出数组 */
function unwrapArray(res: any): any[] {
  if (Array.isArray(res)) return res;
  if (Array.isArray(res?.data)) return res.data;
  return [];
}

async function loadTables() {
  try {
    tableList.value = unwrapArray(await getFlowTables());
    if (!tableList.value.length) {
      ElMessage.warning("未加载到业务表列表，可仍手动填写表名");
    }
  } catch {
    tableList.value = [];
    ElMessage.warning("业务表列表加载失败，可仍手动填写表名");
  }
}

/** 主表联想：按表名/备注过滤；无输入时展示全部，手填值不在列表也照常保留 */
function queryTables(queryString: string, cb: (arr: any[]) => void) {
  const q = (queryString || "").trim().toLowerCase();
  const list = tableList.value
    .filter((tb) => {
      if (!q) return true;
      return tb.tableName.toLowerCase().includes(q) || (tb.remark || "").toLowerCase().includes(q);
    })
    .map((tb) => ({ tableName: tb.tableName, remark: tb.remark || "" }));
  cb(list);
}

/** 通用字段联想：来自当前字段清单，允许手填 */
function queryFieldSuggestions(queryString: string, cb: (arr: any[]) => void) {
  const q = (queryString || "").trim().toLowerCase();
  cb(
    commonFieldOptions.value
      .filter((f) => !q || f.toLowerCase().includes(q))
      .map((f) => ({ value: f }))
  );
}

/** 选中主表建议项后立即导入列 */
function handleMainTableSelect(item: any) {
  if (item?.tableName) {
    form.mainTable = item.tableName;
    importFields();
  }
}

async function reload() {
  if (!props.flowCode) return;
  try {
    const res: any = await getFlowConfig(props.flowCode);
    const cfg = res || {};
    form.mainTable = cfg.mainTable || "";
    form.bizType = cfg.bizType || "";
    form.statusField = cfg.statusField || "";
    form.messageField = cfg.messageField || "";
    form.flowInstanceField = cfg.flowInstanceField || "";
    form.fields = Array.isArray(cfg.fields) ? cfg.fields.map(clone) : [];
  } catch { /* 配置未就绪，保持为空 */ }
  await loadTables();
}

const clone = (f: any) => ({
  // 列接口(ColumnMeta)不返回 fieldKey，导入时按「表.列」补齐；已保存字段(FieldItem)自带 fieldKey
  fieldKey: f.fieldKey || (f.tableName ? f.tableName + "." + f.columnName : f.columnName),
  tableName: f.tableName, columnName: f.columnName,
  label: f.label, columnType: f.columnType, columnComment: f.columnComment,
  primaryKey: !!f.primaryKey, audit: !!f.audit, configurable: f.configurable !== false,
  defaultPerm: f.defaultPerm || "readonly",
});

async function handleMainTableChange(val: string) {
  if (val) await importFields();
}

/** 从主表结构导入可配列（覆盖同 key），主键/审计列由后端已过滤（configurable=1） */
async function importFields() {
  if (!form.mainTable) {
    ElMessage.warning(t('formBind.mainTableRequired'));
    return;
  }
  importing.value = true;
  try {
    const cols = unwrapArray(await getFlowColumns(form.mainTable));
    // 仅可配列可进字段清单
    const configurable = cols.filter((c: any) => c.configurable !== false);
    const byKey = new Map(form.fields.map(f => [f.fieldKey, f]));
    configurable.forEach((c: any) => byKey.set(c.tableName + "." + c.columnName, clone(c)));
    form.fields = Array.from(byKey.values());
    ElMessage.success(t('formBind.imported', { n: configurable.length }));
  } catch { ElMessage.error(t('formBind.importFail')); }
  finally { importing.value = false; }
}

function removeField(index: number) {
  form.fields.splice(index, 1);
}

function confirmAddField() {
  if (!customField.tableName || !customField.columnName) {
    ElMessage.warning(t('formBind.fieldTableRequired'));
    return;
  }
  const fieldKey = customField.tableName + "." + customField.columnName;
  const dup = form.fields.find(f => f.fieldKey === fieldKey);
  const item = clone({
    fieldKey, tableName: customField.tableName, columnName: customField.columnName,
    label: customField.label || customField.columnName, columnType: customField.columnType || "varchar",
    columnComment: customField.label || customField.columnName, primaryKey: false, audit: false,
    configurable: true, defaultPerm: "readonly",
  });
  if (dup) {
    Object.assign(dup, item);
  } else {
    form.fields.push(item);
  }
  customField.tableName = ""; customField.columnName = ""; customField.label = ""; customField.columnType = "";
  addFieldDialog.value = false;
  ElMessage.success(t('formBind.customFieldAdded'));
}

/**
 * 保存绑定配置（由设计器顶部「保存」统一触发，不再单独提供按钮）。
 * 无 flowCode 或未配置主表时静默跳过（视为无需保存）；失败返回 false 由上层提示。
 */
async function saveBinding(): Promise<boolean> {
  if (!props.flowCode) return true;          // 新流程尚未生成编码，无可保存
  if (!form.mainTable) return true;          // 未配置主表 = 不使用绑定，跳过
  saving.value = true;
  try {
    await saveFlowConfig(props.flowCode, {
      flowCode: props.flowCode,
      mainTable: form.mainTable,
      bizType: form.bizType || null,
      statusField: form.statusField || null,
      messageField: form.messageField || null,
      flowInstanceField: form.flowInstanceField || null,
      fields: form.fields.map(f => ({
        fieldKey: f.fieldKey, tableName: f.tableName, columnName: f.columnName,
        label: f.label, columnType: f.columnType, columnComment: f.columnComment,
        primaryKey: !!f.primaryKey, audit: !!f.audit, configurable: f.configurable !== false,
        defaultPerm: f.defaultPerm || "readonly",
      })),
    }) as any;
    return true;
  } catch {
    return false;
  } finally { saving.value = false; }
}

defineExpose({ reload, saveBinding });
</script>

<style lang="scss" scoped>
.ml8 { margin-left: 8px; }
.hint { font-size: 12px; color: var(--el-text-color-secondary); line-height: 1.5; margin-top: 4px; }
// 主表联想下拉里的备注（表注释），弱化显示
:deep(.sug-remark) { margin-left: 8px; color: var(--el-text-color-secondary); font-size: 12px; }
.key-text { font-size: 12px; color: var(--el-text-color-regular); font-family: var(--el-font-family-mono, monospace); }
.field-list .type-text { color: var(--el-text-color-secondary); font-size: 12px; }
.field-actions { margin-top: 8px; }
.empty-tip { color: var(--el-text-color-secondary); font-size: 12px; padding: 12px 0; }
</style>