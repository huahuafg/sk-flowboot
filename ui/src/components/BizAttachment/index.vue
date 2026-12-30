<template>
  <div class="biz-attachment">
    <div class="toolbar mb-2 flex items-center justify-between gap-2">
      <div class="flex items-center gap-2">
        <el-upload
          v-if="!readonly"
          :show-file-list="false"
          :http-request="handleCustomUpload"
          multiple
        >
          <el-button type="primary" size="small" :loading="activeUploadsCount > 0">
            上传附件{{ activeUploadsCount > 0 ? ` (${activeUploadsCount}个进行中)` : "" }}
          </el-button>
        </el-upload>
        <el-button v-if="attachments.length > 0" size="small" @click="handleBatchZip">
          打包下载 ({{ attachments.length }})
        </el-button>
      </div>
      <span class="text-xs text-gray-400">支持 Word/PDF/图片在线预览、分片续传与秒传</span>
    </div>

    <!-- 多文件独立上传队列进度 -->
    <div v-if="uploadTasks.length > 0" class="mb-2 space-y-1">
      <div
        v-for="task in uploadTasks"
        :key="task.uid"
        class="flex items-center gap-2 rounded bg-gray-50 px-2 py-1 text-xs"
      >
        <span class="max-w-52 truncate">{{ task.name }}</span>
        <el-progress
          :percentage="task.percent"
          :status="task.status === 'error' ? 'exception' : task.status === 'done' ? 'success' : undefined"
          :stroke-width="6"
          class="flex-1"
        />
        <span v-if="task.error" class="text-red-500">{{ task.error }}</span>
      </div>
    </div>

    <div ref="tableWrapperRef" class="biz-attachment__table-wrap">
      <el-table
        :data="attachments"
        size="small"
        border
        row-key="attachmentId"
        empty-text="暂无附件"
        style="width: 100%"
        table-layout="fixed"
      >
        <el-table-column v-if="canReorderAll" label="排序" width="44" align="center">
          <template #default>
            <span class="drag-handle cursor-move select-none text-gray-400" title="按住拖拽排序">⋮⋮</span>
          </template>
        </el-table-column>
        <el-table-column label="文件名" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="font-medium">{{ row.originalName }}</span>
            <el-tag size="small" class="ml-1" type="info">v{{ row.versionNo }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="上传人" width="88" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.uploaderName || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="大小" width="76" align="right">
          <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="188" align="center">
          <template #default="{ row }">
            <div class="attach-ops">
              <el-button link type="primary" size="small" @click="handlePreview(row as BizAttachmentVO)">
                预览
              </el-button>
              <el-button link type="primary" size="small" @click="handleDownload(row as BizAttachmentVO)">
                下载
              </el-button>
              <el-button link type="info" size="small" @click="openVersions(row as BizAttachmentVO)">
                版本
              </el-button>
              <el-button
                v-if="!readonly && row.canModify !== false && isOffice(row.ext)"
                link
                type="warning"
                size="small"
                @click="handleEdit(row as BizAttachmentVO)"
              >
                编辑
              </el-button>
              <el-popconfirm
                v-if="!readonly && row.canModify !== false"
                title="确定移除该附件吗？"
                @confirm="handleUnbind(row.attachmentId)"
              >
                <template #reference>
                  <el-button link type="danger" size="small">移除</el-button>
                </template>
              </el-popconfirm>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 在线预览/编辑弹窗 -->
    <el-dialog
      v-model="previewVisible"
      :title="previewTitle"
      width="85%"
      top="4vh"
      destroy-on-close
      @closed="handlePreviewClosed"
    >
      <FilePreviewContent
        :preview-info="previewInfo"
        :loading="previewLoading"
        @download="activePreviewRow && handleDownload(activePreviewRow)"
      />
      <template v-if="previewInfo?.mode === 'DOCONLINE' && previewInfo.editable" #footer>
        <span class="mr-3 text-xs text-gray-400">编辑后请先在编辑器内保存，再点击同步或关闭弹窗自动生成新版本</span>
        <el-button type="primary" :loading="syncingDoc" @click="syncDocOnlineNow">
          同步生成新版本
        </el-button>
        <el-button @click="previewVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 版本历史弹窗 -->
    <el-dialog v-model="versionVisible" title="文件版本历史" width="680px">
      <el-table :data="versions" size="small" border>
        <el-table-column label="版本" width="90">
          <template #default="{ row }">
            v{{ row.versionNo }}
            <el-tag v-if="row.isLatest === 1" size="small" type="success">当前</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="来源" width="130" prop="sourceType" />
        <el-table-column label="说明" prop="changeSummary" show-overflow-tooltip />
        <el-table-column label="时间" width="165" prop="createTime" />
        <el-table-column label="操作" width="130">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="downloadVersion(row as FileVersionVO)">下载</el-button>
            <el-button
              v-if="!readonly && activeVersionRow?.canModify !== false && row.isLatest !== 1"
              link
              type="warning"
              size="small"
              @click="handleRollback(row as FileVersionVO)"
            >
              回滚
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted, onBeforeUnmount, nextTick } from "vue";
import { ElMessage, type UploadRequestOptions } from "element-plus";
import Sortable from "sortablejs";
import FilePreviewContent from "@/components/FilePreviewContent/index.vue";
import FileAPI, {
  BizAttachmentAPI,
  FileCenterAPI,
  uploadFileWithChunks,
  type BizAttachmentVO,
  type FilePreviewVO,
  type FileVersionVO,
  type IdType,
} from "@/api/file";

interface UploadTaskItem {
  uid: string;
  name: string;
  percent: number;
  status: "uploading" | "done" | "error";
  error?: string;
}

const props = withDefaults(
  defineProps<{
    bizType: string;
    bizId: IdType;
    slotKey?: string;
    readonly?: boolean;
  }>(),
  {
    slotKey: "default",
    readonly: false,
  }
);

const tableWrapperRef = ref<HTMLElement | null>(null);
let sortableInstance: Sortable | null = null;

const attachments = ref<BizAttachmentVO[]>([]);
const uploadTasks = ref<UploadTaskItem[]>([]);
const activeUploadsCount = computed(
  () => uploadTasks.value.filter((t) => t.status === "uploading").length
);

/** 仅当非只读且当前用户对列表内全部附件均具备修改权时，开放拖拽排序 */
const canReorderAll = computed(
  () =>
    !props.readonly &&
    attachments.value.length > 1 &&
    attachments.value.every((a) => a.canModify !== false)
);

const previewVisible = ref(false);
const previewLoading = ref(false);
const previewTitle = ref("文件预览");
const previewInfo = ref<FilePreviewVO | null>(null);
const activePreviewRow = ref<BizAttachmentVO | null>(null);
const syncingDoc = ref(false);

const versionVisible = ref(false);
const versions = ref<FileVersionVO[]>([]);
const activeVersionRow = ref<BizAttachmentVO | null>(null);

function initSortable() {
  if (sortableInstance) {
    sortableInstance.destroy();
    sortableInstance = null;
  }
  if (!canReorderAll.value || !tableWrapperRef.value) return;
  const tbody = tableWrapperRef.value.querySelector(".el-table__body-wrapper tbody") as HTMLElement | null;
  if (!tbody) return;
  sortableInstance = Sortable.create(tbody, {
    handle: ".drag-handle",
    animation: 150,
    onEnd: async ({ oldIndex, newIndex }) => {
      if (oldIndex == null || newIndex == null || oldIndex === newIndex) return;
      const list = [...attachments.value];
      const [moved] = list.splice(oldIndex, 1);
      list.splice(newIndex, 0, moved);
      attachments.value = list;
      try {
        await BizAttachmentAPI.reorder({
          bizType: props.bizType,
          bizId: props.bizId,
          slotKey: props.slotKey,
          attachmentIds: list.map((i) => i.attachmentId),
        });
      } catch {
        await loadAttachments();
      }
    },
  });
}

async function loadAttachments() {
  if (!props.bizType || !props.bizId) return;
  attachments.value = await BizAttachmentAPI.list(props.bizType, props.bizId, props.slotKey);
  await nextTick();
  initSortable();
}

async function handleCustomUpload(options: UploadRequestOptions) {
  const uid = `${Date.now()}_${Math.random().toString(36).slice(2, 8)}`;
  const task: UploadTaskItem = {
    uid,
    name: options.file.name,
    percent: 0,
    status: "uploading",
  };
  uploadTasks.value.push(task);

  try {
    await uploadFileWithChunks(options.file, {
      bizType: props.bizType,
      bizId: props.bizId,
      slotKey: props.slotKey,
      onProgress: (p) => {
        task.percent = p;
      },
    });
    task.percent = 100;
    task.status = "done";
    ElMessage.success(`「${options.file.name}」上传成功`);
    await loadAttachments();
    setTimeout(() => {
      uploadTasks.value = uploadTasks.value.filter((t) => t.uid !== uid);
    }, 2500);
  } catch (e: any) {
    task.status = "error";
    task.error = e?.message || "上传失败";
    if (!e?._handled) {
      ElMessage.error(`「${options.file.name}」${task.error}`);
    }
  }
}

async function handlePreview(row: BizAttachmentVO) {
  activePreviewRow.value = row;
  previewTitle.value = `预览：${row.originalName}`;
  previewInfo.value = null;
  previewVisible.value = true;
  previewLoading.value = true;
  try {
    previewInfo.value = await FileCenterAPI.preview(row.fileGroupId);
  } catch {
    previewVisible.value = false;
  } finally {
    previewLoading.value = false;
  }
}

async function handleEdit(row: BizAttachmentVO) {
  activePreviewRow.value = row;
  previewTitle.value = `在线协同编辑：${row.originalName}`;
  previewInfo.value = null;
  previewVisible.value = true;
  previewLoading.value = true;
  try {
    previewInfo.value = await FileCenterAPI.edit(row.fileGroupId);
  } catch {
    previewVisible.value = false;
  } finally {
    previewLoading.value = false;
  }
}

async function syncDocOnlineNow() {
  if (!activePreviewRow.value || !previewInfo.value?.editable) return;
  syncingDoc.value = true;
  try {
    const ver = await FileCenterAPI.syncDocOnline(
      activePreviewRow.value.fileGroupId,
      previewInfo.value.documentId
    );
    ElMessage.success(`文档已同步，当前版本 v${ver.versionNo}`);
    await loadAttachments();
  } finally {
    syncingDoc.value = false;
  }
}

async function handlePreviewClosed() {
  const wasEditable = previewInfo.value?.mode === "DOCONLINE" && previewInfo.value.editable;
  const targetRow = activePreviewRow.value;
  const docId = previewInfo.value?.documentId;
  previewInfo.value = null;

  if (wasEditable && targetRow) {
    try {
      await FileCenterAPI.syncDocOnline(targetRow.fileGroupId, docId);
      await loadAttachments();
    } catch {
      // 用户可能未保存直接关闭，不弹干扰报错
    }
  }
}

function handleDownload(row: BizAttachmentVO) {
  FileAPI.download(row.downloadUrl, row.originalName);
}

function handleBatchZip() {
  FileCenterAPI.batchDownloadZip({
    bizType: props.bizType,
    bizId: props.bizId,
    slotKey: props.slotKey,
    zipName: `${props.bizType}_${props.bizId}`,
  });
}

async function openVersions(row: BizAttachmentVO) {
  activeVersionRow.value = row;
  versions.value = await FileCenterAPI.listVersions(row.fileGroupId);
  versionVisible.value = true;
}

function downloadVersion(ver: FileVersionVO) {
  FileAPI.download(`${ver.downloadUrl}?versionId=${ver.versionId}`, ver.originalName);
}

async function handleRollback(ver: FileVersionVO) {
  await FileCenterAPI.rollbackVersion(ver.fileGroupId, ver.versionId);
  ElMessage.success("已回滚生成新版本");
  versionVisible.value = false;
  await loadAttachments();
}

async function handleUnbind(attachmentId: IdType) {
  await BizAttachmentAPI.unbind(attachmentId);
  ElMessage.success("已移除");
  await loadAttachments();
}

function isOffice(ext?: string) {
  return ["doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp"].includes(
    (ext || "").toLowerCase()
  );
}

function formatSize(bytes?: number | string) {
  const n = Number(bytes);
  if (!n || Number.isNaN(n)) return "-";
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / 1024 / 1024).toFixed(2)} MB`;
}

watch(() => [props.bizType, props.bizId, props.slotKey], loadAttachments);
onMounted(loadAttachments);
onBeforeUnmount(() => {
  if (sortableInstance) {
    sortableInstance.destroy();
    sortableInstance = null;
  }
});

defineExpose({
  reload: loadAttachments,
});
</script>

<style scoped lang="scss">
.biz-attachment__table-wrap {
  width: 100%;
  overflow: hidden;
}

.attach-ops {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 2px;
  flex-wrap: nowrap;

  :deep(.el-button + .el-button) {
    margin-left: 2px;
  }
}
</style>
