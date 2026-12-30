<template>
  <div class="file-preview-content">
    <div v-if="renderError && !loading && !rendering" class="py-8 text-center text-gray-500">
      <p class="mb-3">{{ renderError }}</p>
      <el-button type="primary" size="small" @click="emit('download')">立即下载</el-button>
    </div>

    <!-- 1. DocOnline 协同预览/编辑 -->
    <div
      v-else-if="previewInfo?.mode === 'DOCONLINE' && !loading"
      class="relative"
      style="height: 75vh"
    >
      <iframe :src="previewInfo.url" style="width: 100%; height: 100%; border: none" />
      <div
        v-if="!previewInfo.editable && previewInfo.watermarkText"
        class="preview-watermark"
      >
        <span>{{ previewInfo.watermarkText }}</span>
      </div>
    </div>

    <!-- 2. Word (.docx) 前端内置高保真渲染（兼容 CLIENT_OFFICE 及未重启后端返回的兜底下载流） -->
    <div v-else-if="isClientDocx" class="relative office-preview-shell">
      <div ref="docxContainerRef" class="docx-preview-stage" />
      <div v-if="previewInfo?.watermarkText" class="preview-watermark">
        <span>{{ previewInfo.watermarkText }}</span>
      </div>
    </div>

    <!-- 3. Excel (.xlsx) 前端内置表格渲染 -->
    <div v-else-if="isClientXlsx" class="relative office-preview-shell">
      <el-tabs v-if="excelSheets.length > 0" v-model="activeSheetName" class="px-3 pt-2">
        <el-tab-pane
          v-for="sheet in excelSheets"
          :key="sheet.name"
          :label="sheet.name"
          :name="sheet.name"
        >
          <div class="excel-table-scroll">
            <table class="excel-preview-table">
              <tbody>
                <tr v-for="(row, rIdx) in sheet.rows" :key="rIdx">
                  <td v-for="(cell, cIdx) in row" :key="cIdx">{{ cell }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </el-tab-pane>
      </el-tabs>
      <el-empty v-else-if="!loading && !rendering" description="工作簿为空" :image-size="56" />
      <div v-if="previewInfo?.watermarkText" class="preview-watermark">
        <span>{{ previewInfo.watermarkText }}</span>
      </div>
    </div>

    <!-- 4. 图片 / PDF / 文本直览 -->
    <div
      v-else-if="
        !loading &&
        (previewInfo?.mode === 'DIRECT_STREAM' || previewInfo?.mode === 'PRESIGNED')
      "
      class="relative flex justify-center"
    >
      <img
        v-if="isImage && resolvedBlobUrl"
        :src="resolvedBlobUrl"
        style="max-width: 100%; max-height: 75vh; object-fit: contain"
      />
      <pre v-else-if="isText" class="text-preview-box">{{ textContent }}</pre>
      <iframe
        v-else-if="resolvedBlobUrl"
        :src="resolvedBlobUrl"
        style="width: 100%; height: 75vh; border: none"
      />
      <div v-if="previewInfo.watermarkText" class="preview-watermark">
        <span>{{ previewInfo.watermarkText }}</span>
      </div>
    </div>

    <!-- 5. 确实不支持在线预览的格式 -->
    <div v-else-if="previewInfo && !loading && !rendering" class="py-8 text-center text-gray-500">
      <p class="mb-3">
        当前文件类型（.{{ extLower || "未知" }}）不支持在线预览，请下载查看。
      </p>
      <el-button type="primary" size="small" @click="emit('download')">立即下载</el-button>
    </div>

    <!-- 加载遮罩（保持渲染容器挂载，避免 docxContainerRef 为空） -->
    <div v-if="loading || rendering" class="preview-loading-overlay">
      正在加载预览...
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from "vue";
import { renderAsync } from "docx-preview";
import ExcelJS from "exceljs";
import { FileCenterAPI, type FilePreviewVO } from "@/api/file";

interface ExcelSheetData {
  name: string;
  rows: string[][];
}

const props = defineProps<{
  previewInfo: FilePreviewVO | null;
  loading?: boolean;
}>();

const emit = defineEmits<{
  (e: "download"): void;
}>();

const rendering = ref(false);
const renderError = ref("");
const resolvedBlobUrl = ref("");
const textContent = ref("");
const docxContainerRef = ref<HTMLElement | null>(null);
const excelSheets = ref<ExcelSheetData[]>([]);
const activeSheetName = ref("");
let activeObjectUrl: string | null = null;
let renderSeq = 0;

function extractNormalizedExt(info: FilePreviewVO | null): string {
  if (!info) return "";
  const raw = (info.ext || "").trim().replace(/^\./, "").toLowerCase();
  if (raw) return raw;
  const fileName = (info.fileName || "").trim();
  const dotIdx = fileName.lastIndexOf(".");
  if (dotIdx >= 0 && dotIdx < fileName.length - 1) {
    return fileName.slice(dotIdx + 1).toLowerCase();
  }
  return "";
}

const extLower = computed(() => extractNormalizedExt(props.previewInfo));
const isImage = computed(() =>
  ["jpg", "jpeg", "png", "gif", "bmp", "webp"].includes(extLower.value)
);
const isText = computed(() => ["txt", "md", "json", "csv"].includes(extLower.value));
const isClientDocx = computed(
  () =>
    !!props.previewInfo?.url &&
    props.previewInfo.mode !== "DOCONLINE" &&
    extLower.value === "docx"
);
const isClientXlsx = computed(
  () =>
    !!props.previewInfo?.url &&
    props.previewInfo.mode !== "DOCONLINE" &&
    extLower.value === "xlsx"
);

function cleanup() {
  if (activeObjectUrl) {
    window.URL.revokeObjectURL(activeObjectUrl);
    activeObjectUrl = null;
  }
  resolvedBlobUrl.value = "";
  textContent.value = "";
  excelSheets.value = [];
  activeSheetName.value = "";
  renderError.value = "";
  if (docxContainerRef.value) {
    docxContainerRef.value.innerHTML = "";
  }
}

function inferMimeByExt(ext: string, fallback?: string): string {
  if (fallback && !fallback.includes("octet-stream")) return fallback;
  switch (ext) {
    case "pdf":
      return "application/pdf";
    case "png":
      return "image/png";
    case "jpg":
    case "jpeg":
      return "image/jpeg";
    case "gif":
      return "image/gif";
    case "bmp":
      return "image/bmp";
    case "webp":
      return "image/webp";
    default:
      return fallback || "application/octet-stream";
  }
}

function formatExcelCellValue(val: any): string {
  if (val == null) return "";
  if (typeof val === "object") {
    if (val instanceof Date) return val.toLocaleDateString();
    if ("richText" in val && Array.isArray(val.richText)) {
      return val.richText.map((r: any) => r?.text ?? "").join("");
    }
    if ("text" in val) return String(val.text ?? "");
    if ("result" in val) return String(val.result ?? "");
    return JSON.stringify(val);
  }
  return String(val);
}

async function renderPreview(info: FilePreviewVO | null) {
  const seq = ++renderSeq;
  cleanup();
  if (!info) return;

  const ext = extractNormalizedExt(info);

  // Word (.docx) / Excel (.xlsx)：只要非 DocOnline 且存在可拉取 URL，均启用前端内置高保真渲染
  if (info.mode !== "DOCONLINE" && info.url && (ext === "docx" || ext === "xlsx")) {
    rendering.value = true;
    try {
      const buffer = await FileCenterAPI.fetchAuthenticatedArrayBuffer(info.url);
      if (seq !== renderSeq) return;

      if (ext === "docx") {
        await nextTick();
        if (seq !== renderSeq) return;
        const container = docxContainerRef.value;
        if (!container) {
          throw new Error("Word 预览容器未挂载");
        }
        container.innerHTML = "";
        await renderAsync(buffer, container, undefined, {
          inWrapper: true,
          ignoreWidth: false,
          ignoreHeight: false,
          breakPages: true,
          useBase64URL: true,
        });
      } else if (ext === "xlsx") {
        const workbook = new ExcelJS.Workbook();
        await workbook.xlsx.load(buffer);
        if (seq !== renderSeq) return;
        const sheets: ExcelSheetData[] = [];
        workbook.eachSheet((ws) => {
          const rows: string[][] = [];
          const maxRows = Math.min(ws.rowCount || 0, 500);
          const maxCols = Math.min(ws.columnCount || 0, 40);
          for (let r = 1; r <= maxRows; r++) {
            const row = ws.getRow(r);
            const rowArr: string[] = [];
            for (let c = 1; c <= maxCols; c++) {
              rowArr.push(formatExcelCellValue(row.getCell(c).value));
            }
            rows.push(rowArr);
          }
          sheets.push({ name: ws.name, rows });
        });
        excelSheets.value = sheets;
        activeSheetName.value = sheets[0]?.name || "";
      }
    } catch (err) {
      if (seq !== renderSeq) return;
      console.error("[FilePreviewContent] Office 预览渲染失败", err);
      renderError.value = "文档在线渲染失败，可能文件已损坏或格式不兼容，请下载查看";
    } finally {
      if (seq === renderSeq) {
        rendering.value = false;
      }
    }
    return;
  }

  if (info.mode === "PRESIGNED") {
    if (isText.value) {
      rendering.value = true;
      try {
        const resp = await fetch(info.url);
        const text = await resp.text();
        if (seq === renderSeq) {
          textContent.value = text;
        }
      } catch {
        if (seq === renderSeq) {
          renderError.value = "加载文本预览失败，请下载查看";
        }
      } finally {
        if (seq === renderSeq) {
          rendering.value = false;
        }
      }
    } else {
      resolvedBlobUrl.value = info.url;
    }
    return;
  }

  if (info.mode === "DIRECT_STREAM") {
    rendering.value = true;
    try {
      if (isText.value) {
        const text = await FileCenterAPI.fetchAuthenticatedText(info.url);
        if (seq === renderSeq) {
          textContent.value = text;
        }
      } else {
        const mime = inferMimeByExt(ext, info.mimeType);
        const objUrl = await FileCenterAPI.fetchAuthenticatedBlobUrl(info.url, mime);
        if (seq !== renderSeq) {
          window.URL.revokeObjectURL(objUrl);
          return;
        }
        activeObjectUrl = objUrl;
        resolvedBlobUrl.value = activeObjectUrl;
      }
    } catch {
      if (seq === renderSeq) {
        renderError.value = "加载文件预览失败，请下载查看";
      }
    } finally {
      if (seq === renderSeq) {
        rendering.value = false;
      }
    }
    return;
  }

  if (info.mode === "CLIENT_OFFICE") {
    renderError.value = `暂不支持 .${ext || "未知"} 的在线渲染，请下载查看`;
  }
}

watch(
  () => props.previewInfo,
  (val) => {
    renderPreview(val);
  },
  { immediate: true }
);

onBeforeUnmount(cleanup);
</script>

<style scoped lang="scss">
.file-preview-content {
  position: relative;
  width: 100%;
  min-height: 200px;
}

.preview-loading-overlay {
  position: absolute;
  inset: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(255, 255, 255, 0.82);
  color: var(--el-text-color-secondary);
  font-size: 14px;
}

.preview-watermark {
  pointer-events: none;
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;

  span {
    transform: rotate(-24deg);
    user-select: none;
    font-size: 20px;
    color: rgba(0, 0, 0, 0.14);
  }
}

.office-preview-shell {
  height: 75vh;
  overflow: auto;
  background: #f3f4f6;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.docx-preview-stage {
  min-height: 100%;

  :deep(.docx-wrapper) {
    background: #f3f4f6;
    padding: 16px;
  }

  :deep(.docx-wrapper > section.docx) {
    box-shadow: 0 2px 10px rgba(15, 23, 42, 0.12);
    margin-bottom: 16px;
  }
}

.excel-table-scroll {
  max-height: calc(75vh - 64px);
  overflow: auto;
  background: #fff;
  border: 1px solid var(--el-border-color-lighter);
}

.excel-preview-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;

  td {
    border: 1px solid #e5e7eb;
    padding: 6px 10px;
    white-space: nowrap;
    color: #303133;
  }

  tr:first-child td {
    background: #f8fafc;
    font-weight: 600;
  }
}

.text-preview-box {
  width: 100%;
  max-height: 75vh;
  overflow: auto;
  margin: 0;
  padding: 16px;
  background: var(--el-fill-color-extra-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 13px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
  color: var(--el-text-color-primary);
}
</style>
