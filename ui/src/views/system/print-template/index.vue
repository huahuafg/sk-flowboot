<template>
  <div class="app-container">
    <el-card shadow="never">
      <div class="mb-3 flex items-center justify-between">
        <div class="flex items-center gap-2">
          <el-input
            v-model="query.keyword"
            placeholder="模板编码/名称"
            clearable
            style="width: 220px"
            @keyup.enter="handleSearch"
          />
          <el-input
            v-model="query.bizType"
            placeholder="业务类型"
            clearable
            style="width: 140px"
            @keyup.enter="handleSearch"
          />
          <el-button type="primary" @click="handleSearch">查询</el-button>
        </div>
        <el-button v-has-perm="'sys:print:template:create'" type="primary" @click="openDialog()">
          新建模板
        </el-button>
      </div>

      <el-table :data="list" border>
        <el-table-column label="模板编码" prop="templateCode" width="160" />
        <el-table-column label="模板名称" prop="templateName" min-width="170" />
        <el-table-column label="业务类型" prop="bizType" width="110" />
        <el-table-column label="引擎" prop="engineType" width="105" />
        <el-table-column label="纸张/方向" width="160">
          <template #default="{ row }">
            {{ row.paperSize === "CUSTOM" ? `${row.paperWidthMm}×${row.paperHeightMm}mm` : row.paperSize }}
            / {{ row.orientation }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="85" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? "启用" : "停用" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="success" size="small" @click="openPreviewTest(row as PrintTemplate)">预览测试</el-button>
            <el-button
              v-has-perm="'sys:print:template:update'"
              link
              type="primary"
              size="small"
              @click="openDialog(row as PrintTemplate)"
            >
              编辑
            </el-button>
            <el-popconfirm
              v-has-perm="'sys:print:template:delete'"
              title="确定删除该模板吗？"
              @confirm="remove(row.id)"
            >
              <template #reference>
                <el-button link type="danger" size="small">删除</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>

      <pagination
        v-model:page="query.current"
        v-model:limit="query.size"
        :total="total"
        @pagination="loadData"
      />
    </el-card>

    <!-- 模板编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑打印模板' : '新建打印模板'" width="760px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="模板编码" prop="templateCode">
          <el-input v-model="form.templateCode" placeholder="如 LEAVE_FORM_A4" />
        </el-form-item>
        <el-form-item label="模板名称" prop="templateName">
          <el-input v-model="form.templateName" placeholder="如 请假审批套打单" />
        </el-form-item>
        <el-form-item label="业务类型" prop="bizType">
          <el-input v-model="form.bizType" placeholder="如 leave / contract" />
        </el-form-item>
        <el-form-item label="引擎类型" prop="engineType">
          <el-radio-group v-model="form.engineType">
            <el-radio value="HTML_PDF">HTML_PDF</el-radio>
            <el-radio value="EXCEL">EXCEL</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="纸张与方向" prop="paperSize">
          <div class="flex flex-wrap items-center gap-2">
            <el-select v-model="form.paperSize" style="width: 120px">
              <el-option label="A4" value="A4" />
              <el-option label="A5" value="A5" />
              <el-option label="自定义" value="CUSTOM" />
            </el-select>
            <el-select v-model="form.orientation" style="width: 140px">
              <el-option label="纵向 (PORTRAIT)" value="PORTRAIT" />
              <el-option label="横向 (LANDSCAPE)" value="LANDSCAPE" />
            </el-select>
            <template v-if="form.paperSize === 'CUSTOM'">
              <el-input-number v-model="form.paperWidthMm" :min="20" :max="1000" placeholder="宽(mm)" style="width: 130px" />
              <span class="text-xs text-gray-500">×</span>
              <el-input-number v-model="form.paperHeightMm" :min="20" :max="1000" placeholder="高(mm)" style="width: 130px" />
              <span class="text-xs text-gray-500">mm</span>
            </template>
          </div>
        </el-form-item>
        <el-form-item label="水印规则">
          <el-input v-model="form.watermarkRule" placeholder="如 ${userName} ${now}" />
        </el-form-item>
        <el-form-item label="防伪二维码规则">
          <el-input v-model="form.qrCodeRule" placeholder="如 https://verify.example.com/doc/${main.id}" />
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item v-if="form.engineType === 'HTML_PDF'" label="模板内容" prop="templateContent">
          <el-input
            v-model="form.templateContent"
            type="textarea"
            :rows="8"
            placeholder="支持 Velocity 语法，如 ${main.title} 与 #foreach($row in $details)，二维码可使用 ${qrCodeDataUri}"
          />
        </el-form-item>
        <el-form-item v-else label="Excel 模板文件" prop="excelFileGroupId">
          <div class="flex w-full items-center gap-2">
            <el-input
              v-model="form.excelFileGroupId"
              placeholder="输入文件中心 fileGroupId（字符串，防雪花 ID 精度丢失）"
              clearable
            />
            <el-upload :show-file-list="false" accept=".xlsx" :http-request="uploadExcelTemplate">
              <el-button :loading="uploadingExcel">上传 .xlsx</el-button>
            </el-upload>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 在线预览测试弹窗 -->
    <el-dialog v-model="testDialogVisible" title="打印模板在线预览测试" width="460px">
      <el-form :model="testForm" label-width="95px">
        <el-form-item label="模板编码">
          <el-input v-model="testForm.templateCode" disabled />
        </el-form-item>
        <el-form-item label="业务类型">
          <el-input v-model="testForm.bizType" placeholder="需存在对应的 PrintDataProvider" />
        </el-form-item>
        <el-form-item label="业务单据ID">
          <el-input v-model="testForm.bizId" placeholder="输入测试业务单据 ID" />
        </el-form-item>
        <el-form-item label="输出格式">
          <el-radio-group v-model="testForm.outputFormat">
            <el-radio value="pdf">PDF</el-radio>
            <el-radio v-if="testEngineType === 'HTML_PDF'" value="html">HTML</el-radio>
            <el-radio v-if="testEngineType === 'EXCEL'" value="xlsx">Excel (.xlsx)</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="testDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="testingPreview" @click="runPreviewTest">生成预览</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted } from "vue";
import { ElMessage, type FormInstance, type FormRules, type UploadRequestOptions } from "element-plus";
import { PrintAPI, type PrintTemplate } from "@/api/print";
import { FileCenterAPI, type IdType } from "@/api/file";

const list = ref<PrintTemplate[]>([]);
const total = ref(0);
const query = ref({ keyword: "", bizType: "", current: 1, size: 20 });

const dialogVisible = ref(false);
const formRef = ref<FormInstance>();
const uploadingExcel = ref(false);
const form = ref<PrintTemplate>({
  templateCode: "",
  templateName: "",
  bizType: "",
  engineType: "HTML_PDF",
  paperSize: "A4",
  orientation: "PORTRAIT",
  templateContent: "",
  excelFileGroupId: "",
  watermarkRule: "",
  qrCodeRule: "",
  status: 1,
});

const rules: FormRules = {
  templateCode: [
    { required: true, message: "请输入模板编码", trigger: "blur" },
    { pattern: /^[A-Za-z0-9_-]+$/, message: "仅允许字母、数字、下划线和中划线", trigger: "blur" },
  ],
  templateName: [{ required: true, message: "请输入模板名称", trigger: "blur" }],
  engineType: [{ required: true, message: "请选择引擎类型", trigger: "change" }],
  paperSize: [{ required: true, message: "请选择纸张规格", trigger: "change" }],
};

const testDialogVisible = ref(false);
const testEngineType = ref<"HTML_PDF" | "EXCEL">("HTML_PDF");
const testingPreview = ref(false);
const testForm = ref({
  templateCode: "",
  bizType: "",
  bizId: "",
  outputFormat: "pdf",
});

function handleSearch() {
  query.value.current = 1;
  loadData();
}

async function loadData() {
  const res = await PrintAPI.listTemplates(query.value);
  list.value = res.records;
  total.value = Number(res.total) || 0;
}

function openDialog(row?: PrintTemplate) {
  form.value = row
    ? {
        ...row,
        excelFileGroupId: row.excelFileGroupId != null ? String(row.excelFileGroupId) : "",
        status: row.status ?? 1,
      }
    : {
        templateCode: "",
        templateName: "",
        bizType: "",
        engineType: "HTML_PDF",
        paperSize: "A4",
        orientation: "PORTRAIT",
        templateContent: "",
        excelFileGroupId: "",
        watermarkRule: "",
        qrCodeRule: "",
        status: 1,
      };
  dialogVisible.value = true;
}

async function uploadExcelTemplate(options: UploadRequestOptions) {
  uploadingExcel.value = true;
  try {
    const ver = await FileCenterAPI.uploadDirect(options.file);
    form.value.excelFileGroupId = String(ver.fileGroupId);
    ElMessage.success(`Excel 模板已上传（fileGroupId=${ver.fileGroupId}）`);
  } finally {
    uploadingExcel.value = false;
  }
}

async function save() {
  if (formRef.value) {
    const valid = await formRef.value.validate().catch(() => false);
    if (!valid) return;
  }
  if (form.value.paperSize === "CUSTOM" && (!form.value.paperWidthMm || !form.value.paperHeightMm)) {
    ElMessage.warning("自定义纸张必须填写宽度与高度(mm)");
    return;
  }
  const payload: PrintTemplate = {
    ...form.value,
    excelFileGroupId: form.value.excelFileGroupId?.trim() || undefined,
  };
  await PrintAPI.saveTemplate(payload);
  ElMessage.success("保存成功");
  dialogVisible.value = false;
  await loadData();
}

async function remove(id?: IdType) {
  if (!id) return;
  await PrintAPI.deleteTemplate(id);
  ElMessage.success("已删除");
  await loadData();
}

function openPreviewTest(row: PrintTemplate) {
  testEngineType.value = row.engineType;
  testForm.value = {
    templateCode: row.templateCode,
    bizType: row.bizType || "",
    bizId: "",
    outputFormat: "pdf",
  };
  testDialogVisible.value = true;
}

async function runPreviewTest() {
  if (!testForm.value.bizId.trim()) {
    ElMessage.warning("请输入测试业务单据 ID");
    return;
  }
  testingPreview.value = true;
  try {
    const res = await PrintAPI.previewBlob({
      templateCode: testForm.value.templateCode,
      bizType: testForm.value.bizType || undefined,
      bizId: testForm.value.bizId.trim(),
      outputFormat: testForm.value.outputFormat,
    });
    const contentType = String(res.headers?.["content-type"] || "application/pdf");
    const blob = new Blob([res.data], { type: contentType });
    const url = window.URL.createObjectURL(blob);
    if (testForm.value.outputFormat === "xlsx") {
      const a = document.createElement("a");
      a.href = url;
      a.download = `${testForm.value.templateCode}_preview.xlsx`;
      a.click();
      setTimeout(() => window.URL.revokeObjectURL(url), 3000);
    } else {
      window.open(url, "_blank");
      setTimeout(() => window.URL.revokeObjectURL(url), 60000);
    }
    testDialogVisible.value = false;
  } finally {
    testingPreview.value = false;
  }
}

onMounted(loadData);
</script>
