<template>
  <div class="file-manager-page">
    <!-- 顶部存储概览卡片 -->
    <div class="stats-grid">
      <div class="stat-card" @click="selectQuickScope('ALL')">
        <div class="stat-card__label">文件总数</div>
        <div class="stat-card__value">{{ stats.totalFiles }}</div>
        <div class="stat-card__sub">{{ stats.isManager ? "全站最新文件视角" : "个人可见范围" }}</div>
      </div>
      <div class="stat-card">
        <div class="stat-card__label">逻辑总容量</div>
        <div class="stat-card__value">{{ formatSize(stats.totalLogicalSize) }}</div>
        <div class="stat-card__sub">物理去重占用 {{ formatSize(stats.totalPhysicalSize) }}</div>
      </div>
      <div class="stat-card" @click="selectQuickScope('BIZ_ATTACHMENT')">
        <div class="stat-card__label">业务附件</div>
        <div class="stat-card__value">{{ stats.bizAttachmentCount }}</div>
        <div class="stat-card__sub">来自审批/单据等业务上传</div>
      </div>
      <div class="stat-card" @click="selectQuickScope('FOLDER')">
        <div class="stat-card__label">目录归档</div>
        <div class="stat-card__value">{{ stats.folderFileCount }}</div>
        <div class="stat-card__sub">
          CAS 去重节省 {{ formatSize(stats.savedSize) }}
        </div>
      </div>
    </div>

    <div class="manager-body">
      <!-- 左侧目录与快捷视图 -->
      <el-card class="folder-panel" shadow="never">
        <template #header>
          <div class="flex items-center justify-between">
            <span class="font-bold">文件分类与目录</span>
            <div class="flex items-center gap-1">
              <el-button type="primary" link size="small" @click="openCreateFolder(false)">根目录</el-button>
              <el-button
                v-if="currentFolder"
                type="primary"
                link
                size="small"
                @click="openCreateFolder(true)"
              >
                子目录
              </el-button>
            </div>
          </div>
        </template>

        <!-- 快捷范围视图 -->
        <div class="quick-nav">
          <button
            v-for="item in quickScopes"
            :key="item.value"
            type="button"
            :class="[
              'quick-nav__item',
              { 'is-active': !currentFolder && query.sourceScope === item.value },
            ]"
            @click="selectQuickScope(item.value)"
          >
            <span>{{ item.label }}</span>
          </button>
        </div>

        <el-divider class="my-3" />

        <el-segmented
          v-model="ownerType"
          :options="[
            { label: '公共资料', value: 'SYS' },
            { label: '部门资料', value: 'DEPT' },
            { label: '我的文件', value: 'USER' },
          ]"
          block
          size="small"
          class="mb-2"
          @change="onOwnerTypeChange"
        />

        <div v-if="currentFolder" class="mb-2 flex items-center justify-between px-1 text-xs">
          <span class="truncate text-gray-500">当前：{{ currentFolder.folderName }}</span>
          <div class="flex shrink-0 items-center gap-1">
            <el-button link type="warning" size="small" @click="openRenameFolder">重命名</el-button>
            <el-popconfirm title="确定删除该空目录吗？" @confirm="confirmDeleteFolder">
              <template #reference>
                <el-button link type="danger" size="small">删除</el-button>
              </template>
            </el-popconfirm>
          </div>
        </div>

        <el-tree
          ref="folderTreeRef"
          :data="folderTree"
          :props="{ label: 'folderName', children: 'children' }"
          node-key="id"
          highlight-current
          default-expand-all
          empty-text="暂无目录，可点右上角新建"
          @node-click="onSelectFolder"
        />
      </el-card>

      <!-- 右侧文件管理列表 -->
      <el-card class="file-list-panel" shadow="never">
        <div class="toolbar-row">
          <div class="toolbar-filters">
            <el-tag v-if="currentFolder" closable size="small" @close="clearFolderFilter">
              目录：{{ currentFolder.folderName }}
            </el-tag>
            <el-input
              v-model="query.keyword"
              placeholder="搜索文件名 / 上传人"
              clearable
              style="width: 210px"
              @keyup.enter="handleSearch"
              @clear="handleSearch"
            />
            <el-select
              v-model="query.category"
              placeholder="文件类型"
              style="width: 120px"
              @change="handleSearch"
            >
              <el-option label="全部类型" value="ALL" />
              <el-option label="Word 文档" value="WORD" />
              <el-option label="PDF 文档" value="PDF" />
              <el-option label="Excel 表格" value="EXCEL" />
              <el-option label="PPT 演示" value="PPT" />
              <el-option label="图片" value="IMAGE" />
              <el-option label="文本/代码" value="TEXT" />
              <el-option label="压缩包" value="ARCHIVE" />
              <el-option label="其他" value="OTHER" />
            </el-select>
            <el-select
              v-model="query.storageType"
              placeholder="存储驱动"
              style="width: 115px"
              @change="handleSearch"
            >
              <el-option label="全部存储" value="ALL" />
              <el-option label="本地存储" value="local" />
              <el-option label="MinIO" value="minio" />
              <el-option label="阿里云 OSS" value="aliyun" />
            </el-select>
            <el-button type="primary" @click="handleSearch">查询</el-button>
            <el-button @click="resetFilters">重置</el-button>
          </div>

          <div class="toolbar-actions">
            <el-upload :show-file-list="false" :http-request="handleUpload" multiple>
              <el-button type="primary" :loading="activeUploadsCount > 0">
                上传文件{{ activeUploadsCount > 0 ? ` (${activeUploadsCount})` : "" }}
              </el-button>
            </el-upload>
            <el-button :disabled="selectedIds.length === 0" @click="handleBatchDownload">
              打包下载 ({{ selectedIds.length }})
            </el-button>
            <el-button
              type="danger"
              plain
              :disabled="selectedModifiableIds.length === 0"
              @click="handleBatchDelete"
            >
              批量删除 ({{ selectedModifiableIds.length }})
            </el-button>
          </div>
        </div>

        <!-- 多文件上传队列进度 -->
        <div v-if="uploadTasks.length > 0" class="mb-3 space-y-1">
          <div
            v-for="task in uploadTasks"
            :key="task.uid"
            class="flex items-center gap-2 rounded bg-gray-50 px-2 py-1 text-xs"
          >
            <span class="max-w-56 truncate">{{ task.name }}</span>
            <el-progress
              :percentage="task.percent"
              :status="task.status === 'error' ? 'exception' : task.status === 'done' ? 'success' : undefined"
              :stroke-width="6"
              class="flex-1"
            />
            <span v-if="task.error" class="text-red-500">{{ task.error }}</span>
          </div>
        </div>

        <el-table
          v-loading="tableLoading"
          :data="files"
          border
          table-layout="fixed"
          class="w-full"
          @selection-change="handleSelectionChange"
        >
          <el-table-column type="selection" width="44" align="center" />
          <el-table-column label="文件名" min-width="220" show-overflow-tooltip>
            <template #default="{ row }">
              <div class="file-name-cell">
                <el-tag size="small" effect="plain" :type="extTagType(row.ext)" class="ext-tag">
                  {{ (row.ext || "file").toUpperCase() }}
                </el-tag>
                <el-link
                  type="primary"
                  underline="hover"
                  class="file-name-link"
                  @click="previewFile(row as FileVersionVO)"
                >
                  {{ row.originalName }}
                </el-link>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="来源 / 目录" width="145" show-overflow-tooltip>
            <template #default="{ row }">
              <el-tag v-if="row.bizLabel" size="small" type="warning" effect="plain">
                {{ row.bizLabel }}
              </el-tag>
              <el-tag v-else-if="row.folderName" size="small" type="success" effect="plain">
                {{ row.folderName }}
              </el-tag>
              <span v-else class="text-xs text-gray-400">未归类</span>
            </template>
          </el-table-column>
          <el-table-column label="上传人" width="100" show-overflow-tooltip>
            <template #default="{ row }">
              {{ row.uploaderName || (row.createBy ? `#${row.createBy}` : "-") }}
            </template>
          </el-table-column>
          <el-table-column label="大小" width="90" align="right">
            <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
          </el-table-column>
          <el-table-column label="版本" width="66" align="center">
            <template #default="{ row }">v{{ row.versionNo }}</template>
          </el-table-column>
          <el-table-column label="存储" width="76" align="center" prop="storageType" />
          <el-table-column label="上传时间" width="160">
            <template #default="{ row }">{{ fmtTime(row.createTime) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="230" align="center">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="previewFile(row as FileVersionVO)">预览</el-button>
              <el-button link type="primary" size="small" @click="downloadFile(row as FileVersionVO)">下载</el-button>
              <el-button
                v-if="row.canModify !== false"
                link
                type="warning"
                size="small"
                @click="openRenameFile(row as FileVersionVO)"
              >
                重命名
              </el-button>
              <el-button
                v-if="row.canModify !== false"
                link
                type="info"
                size="small"
                @click="openMoveFile(row as FileVersionVO)"
              >
                移动
              </el-button>
              <el-button link type="info" size="small" @click="openVersions(row as FileVersionVO)">版本</el-button>
              <el-popconfirm
                v-if="row.canModify !== false"
                title="确定删除该文件及其关联记录吗？"
                @confirm="deleteFile(row.fileGroupId)"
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
          @pagination="loadFiles"
        />
      </el-card>
    </div>

    <!-- 新建/重命名目录弹窗 -->
    <el-dialog
      v-model="folderDialogVisible"
      :title="folderDialogMode === 'create' ? '新建目录' : '重命名目录'"
      width="420px"
    >
      <el-form label-width="80px">
        <el-form-item v-if="folderDialogMode === 'create'" label="所属空间">
          <el-tag size="small">{{ ownerTypeLabel }}</el-tag>
          <span v-if="createUnderCurrent && currentFolder" class="ml-2 text-xs text-gray-500">
            父目录：{{ currentFolder.folderName }}
          </span>
        </el-form-item>
        <el-form-item label="目录名称">
          <el-input v-model="folderNameInput" placeholder="请输入目录名称" @keyup.enter="confirmFolderDialog" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="folderDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmFolderDialog">确定</el-button>
      </template>
    </el-dialog>

    <!-- 重命名文件弹窗 -->
    <el-dialog v-model="renameFileVisible" title="重命名文件" width="440px">
      <el-form label-width="80px">
        <el-form-item label="新文件名">
          <el-input
            v-model="renameFileInput"
            placeholder="请输入新文件名（自动保留原扩展名）"
            @keyup.enter="confirmRenameFile"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="renameFileVisible = false">取消</el-button>
        <el-button type="primary" :loading="renameSubmitting" @click="confirmRenameFile">确定</el-button>
      </template>
    </el-dialog>

    <!-- 移动文件至目录弹窗 -->
    <el-dialog v-model="moveFileVisible" title="移动文件至目录" width="460px">
      <el-form label-width="88px">
        <el-form-item label="目标文件">
          <span class="text-sm font-medium">{{ activeMoveRow?.originalName }}</span>
        </el-form-item>
        <el-form-item label="目标空间">
          <el-segmented
            v-model="moveOwnerType"
            :options="[
              { label: '公共资料', value: 'SYS' },
              { label: '部门资料', value: 'DEPT' },
              { label: '我的文件', value: 'USER' },
            ]"
            size="small"
            @change="loadMoveFolders"
          />
        </el-form-item>
        <el-form-item label="目标目录">
          <el-tree-select
            v-model="moveTargetFolderId"
            :data="moveFolderOptions"
            node-key="id"
            :props="{ label: 'folderName', children: 'children' }"
            check-strictly
            clearable
            placeholder="留空则移至「未归类」"
            class="w-full"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="moveFileVisible = false">取消</el-button>
        <el-button type="primary" :loading="moveSubmitting" @click="confirmMoveFile">确定移动</el-button>
      </template>
    </el-dialog>

    <!-- 鉴权预览弹窗 -->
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
        @download="activePreviewRow && downloadFile(activePreviewRow)"
      />
    </el-dialog>

    <!-- 版本历史与回滚弹窗 -->
    <el-dialog v-model="versionVisible" title="文件版本历史" width="760px">
      <el-table :data="versions" size="small" border>
        <el-table-column label="版本" width="100">
          <template #default="{ row }">
            v{{ row.versionNo }}
            <el-tag v-if="row.isLatest === 1" size="small" type="success">当前</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="来源" width="120" prop="sourceType" />
        <el-table-column label="上传人" width="100">
          <template #default="{ row }">{{ row.uploaderName || "-" }}</template>
        </el-table-column>
        <el-table-column label="变更说明" prop="changeSummary" show-overflow-tooltip />
        <el-table-column label="创建时间" width="165">
          <template #default="{ row }">{{ fmtTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="downloadVersion(row as FileVersionVO)">
              下载
            </el-button>
            <el-button
              v-if="row.isLatest !== 1 && row.canModify !== false"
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
import { computed, onMounted, ref } from "vue";
import { ElMessage, ElMessageBox, type UploadRequestOptions } from "element-plus";
import FilePreviewContent from "@/components/FilePreviewContent/index.vue";
import FileAPI, {
  FileCenterAPI,
  FileFolderAPI,
  uploadFileWithChunks,
  type FileFolderVO,
  type FilePreviewVO,
  type FileStatsVO,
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

const quickScopes = [
  { label: "全部文件", value: "ALL" },
  { label: "业务附件", value: "BIZ_ATTACHMENT" },
  { label: "目录归档", value: "FOLDER" },
  { label: "未归类文件", value: "UNCATEGORIZED" },
];

const ownerType = ref<"SYS" | "DEPT" | "USER">("SYS");
const ownerTypeLabel = computed(() =>
  ownerType.value === "SYS" ? "公共资料" : ownerType.value === "DEPT" ? "部门资料" : "我的文件"
);

const folderTreeRef = ref();
const folderTree = ref<FileFolderVO[]>([]);
const currentFolder = ref<FileFolderVO | null>(null);

const tableLoading = ref(false);
const files = ref<FileVersionVO[]>([]);
const total = ref(0);
const selectedRows = ref<FileVersionVO[]>([]);
const selectedIds = computed(() => selectedRows.value.map((r) => r.fileGroupId));
const selectedModifiableIds = computed(() =>
  selectedRows.value.filter((r) => r.canModify !== false).map((r) => r.fileGroupId)
);

const stats = ref<FileStatsVO>({
  totalFiles: 0,
  totalLogicalSize: 0,
  totalPhysicalSize: 0,
  savedSize: 0,
  bizAttachmentCount: 0,
  folderFileCount: 0,
  storageCounts: {},
  isManager: false,
});

const query = ref({
  keyword: "",
  sourceScope: "ALL",
  category: "ALL",
  storageType: "ALL",
  current: 1,
  size: 20,
});

const uploadTasks = ref<UploadTaskItem[]>([]);
const activeUploadsCount = computed(
  () => uploadTasks.value.filter((t) => t.status === "uploading").length
);

const folderDialogVisible = ref(false);
const folderDialogMode = ref<"create" | "rename">("create");
const createUnderCurrent = ref(false);
const folderNameInput = ref("");

const renameFileVisible = ref(false);
const renameFileInput = ref("");
const renameSubmitting = ref(false);
const activeRenameRow = ref<FileVersionVO | null>(null);

const moveFileVisible = ref(false);
const moveOwnerType = ref<"SYS" | "DEPT" | "USER">("SYS");
const moveFolderOptions = ref<FileFolderVO[]>([]);
const moveTargetFolderId = ref<IdType | undefined>(undefined);
const moveSubmitting = ref(false);
const activeMoveRow = ref<FileVersionVO | null>(null);

const previewVisible = ref(false);
const previewLoading = ref(false);
const previewTitle = ref("文件预览");
const previewInfo = ref<FilePreviewVO | null>(null);
const activePreviewRow = ref<FileVersionVO | null>(null);

const versionVisible = ref(false);
const versions = ref<FileVersionVO[]>([]);

async function loadStats() {
  try {
    const res = await FileCenterAPI.stats();
    if (res) {
      stats.value = res;
    }
  } catch {
    // 忽略统计加载失败
  }
}

async function loadFolders() {
  folderTree.value = await FileFolderAPI.tree(ownerType.value);
}

async function loadFiles() {
  tableLoading.value = true;
  try {
    const res = await FileCenterAPI.pageByFolder({
      folderId: currentFolder.value?.id,
      keyword: query.value.keyword || undefined,
      sourceScope: currentFolder.value ? undefined : query.value.sourceScope,
      category: query.value.category === "ALL" ? undefined : query.value.category,
      storageType: query.value.storageType === "ALL" ? undefined : query.value.storageType,
      current: query.value.current,
      size: query.value.size,
    });
    files.value = res.records || [];
    total.value = Number(res.total) || 0;
  } finally {
    tableLoading.value = false;
  }
}

function handleSearch() {
  query.value.current = 1;
  loadFiles();
}

function resetFilters() {
  currentFolder.value = null;
  folderTreeRef.value?.setCurrentKey?.(null);
  query.value = {
    keyword: "",
    sourceScope: "ALL",
    category: "ALL",
    storageType: "ALL",
    current: 1,
    size: query.value.size,
  };
  loadFiles();
}

function selectQuickScope(scope: string) {
  currentFolder.value = null;
  folderTreeRef.value?.setCurrentKey?.(null);
  query.value.sourceScope = scope;
  query.value.current = 1;
  loadFiles();
}

function onOwnerTypeChange() {
  currentFolder.value = null;
  query.value.current = 1;
  loadFolders();
  loadFiles();
}

function onSelectFolder(node: FileFolderVO) {
  currentFolder.value = node;
  query.value.current = 1;
  loadFiles();
}

function clearFolderFilter() {
  currentFolder.value = null;
  folderTreeRef.value?.setCurrentKey?.(null);
  query.value.current = 1;
  loadFiles();
}

function handleSelectionChange(rows: FileVersionVO[]) {
  selectedRows.value = rows;
}

function openCreateFolder(underCurrent: boolean) {
  folderDialogMode.value = "create";
  createUnderCurrent.value = underCurrent;
  folderNameInput.value = "";
  folderDialogVisible.value = true;
}

function openRenameFolder() {
  if (!currentFolder.value) return;
  folderDialogMode.value = "rename";
  folderNameInput.value = currentFolder.value.folderName;
  folderDialogVisible.value = true;
}

async function confirmFolderDialog() {
  const name = folderNameInput.value.trim();
  if (!name) {
    ElMessage.warning("请输入目录名称");
    return;
  }
  if (folderDialogMode.value === "create") {
    await FileFolderAPI.create({
      parentId: createUnderCurrent.value && currentFolder.value ? currentFolder.value.id : 0,
      folderName: name,
      ownerType: ownerType.value,
    });
    ElMessage.success("目录已创建");
  } else if (currentFolder.value) {
    await FileFolderAPI.rename(currentFolder.value.id, name);
    currentFolder.value.folderName = name;
    ElMessage.success("目录已重命名");
  }
  folderDialogVisible.value = false;
  await loadFolders();
}

async function confirmDeleteFolder() {
  if (!currentFolder.value) return;
  await FileFolderAPI.delete(currentFolder.value.id);
  ElMessage.success("目录已删除");
  currentFolder.value = null;
  await Promise.all([loadFolders(), loadFiles()]);
}

async function handleUpload(options: UploadRequestOptions) {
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
      folderId: currentFolder.value?.id,
      onProgress: (p) => {
        task.percent = p;
      },
    });
    task.percent = 100;
    task.status = "done";
    ElMessage.success(`「${options.file.name}」上传成功`);
    await Promise.all([loadFiles(), loadStats()]);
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

async function previewFile(row: FileVersionVO) {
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

function handlePreviewClosed() {
  previewInfo.value = null;
  activePreviewRow.value = null;
}

function downloadFile(row: FileVersionVO) {
  FileAPI.download(`/api/v1/files/${row.fileGroupId}/download`, row.originalName);
}

function downloadVersion(ver: FileVersionVO) {
  FileAPI.download(
    `/api/v1/files/${ver.fileGroupId}/download?versionId=${ver.versionId}`,
    `v${ver.versionNo}_${ver.originalName}`
  );
}

function openRenameFile(row: FileVersionVO) {
  activeRenameRow.value = row;
  renameFileInput.value = row.originalName;
  renameFileVisible.value = true;
}

async function confirmRenameFile() {
  if (!activeRenameRow.value) return;
  const name = renameFileInput.value.trim();
  if (!name) {
    ElMessage.warning("请输入新文件名");
    return;
  }
  renameSubmitting.value = true;
  try {
    await FileCenterAPI.renameGroup(activeRenameRow.value.fileGroupId, name);
    ElMessage.success("重命名成功");
    renameFileVisible.value = false;
    await loadFiles();
  } finally {
    renameSubmitting.value = false;
  }
}

async function openMoveFile(row: FileVersionVO) {
  activeMoveRow.value = row;
  moveOwnerType.value = ownerType.value;
  moveTargetFolderId.value = row.folderId || undefined;
  moveFileVisible.value = true;
  await loadMoveFolders();
}

async function loadMoveFolders() {
  moveFolderOptions.value = await FileFolderAPI.tree(moveOwnerType.value);
}

async function confirmMoveFile() {
  if (!activeMoveRow.value) return;
  moveSubmitting.value = true;
  try {
    await FileCenterAPI.moveGroup(activeMoveRow.value.fileGroupId, moveTargetFolderId.value || null);
    ElMessage.success("文件目录已更新");
    moveFileVisible.value = false;
    await Promise.all([loadFiles(), loadStats()]);
  } finally {
    moveSubmitting.value = false;
  }
}

async function openVersions(row: FileVersionVO) {
  versions.value = await FileCenterAPI.listVersions(row.fileGroupId);
  versionVisible.value = true;
}

async function handleRollback(ver: FileVersionVO) {
  await FileCenterAPI.rollbackVersion(ver.fileGroupId, ver.versionId);
  ElMessage.success(`已回滚至 v${ver.versionNo}`);
  versions.value = await FileCenterAPI.listVersions(ver.fileGroupId);
  await loadFiles();
}

async function deleteFile(fileGroupId: IdType) {
  await FileCenterAPI.deleteGroup(fileGroupId);
  ElMessage.success("已删除");
  await Promise.all([loadFiles(), loadStats()]);
}

async function handleBatchDownload() {
  await FileCenterAPI.batchDownloadZip({
    fileGroupIds: selectedIds.value,
    zipName: currentFolder.value?.folderName || "files",
  });
}

async function handleBatchDelete() {
  const ids = selectedModifiableIds.value;
  if (ids.length === 0) return;
  try {
    await ElMessageBox.confirm(
      `确定要删除选中的 ${ids.length} 个文件吗？删除后关联附件记录将同步移除。`,
      "批量删除确认",
      { type: "warning", confirmButtonText: "确定删除", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  const deleted = await FileCenterAPI.batchDelete(ids);
  ElMessage.success(`已删除 ${deleted} 个文件`);
  selectedRows.value = [];
  await Promise.all([loadFiles(), loadStats()]);
}

function extTagType(ext?: string): "primary" | "success" | "warning" | "danger" | "info" {
  const lower = (ext || "").toLowerCase();
  if (["doc", "docx"].includes(lower)) return "primary";
  if (["xls", "xlsx", "csv"].includes(lower)) return "success";
  if (["pdf"].includes(lower)) return "danger";
  if (["jpg", "jpeg", "png", "gif", "webp", "bmp"].includes(lower)) return "warning";
  return "info";
}

function formatSize(bytes?: number | string) {
  const n = Number(bytes || 0);
  if (!n) return "0 B";
  const units = ["B", "KB", "MB", "GB"];
  let i = 0;
  let v = n;
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024;
    i++;
  }
  return `${v.toFixed(i === 0 ? 0 : 1)} ${units[i]}`;
}

function fmtTime(t?: string) {
  if (!t) return "-";
  return String(t).replace("T", " ").slice(0, 19);
}

onMounted(async () => {
  await Promise.all([loadStats(), loadFolders(), loadFiles()]);
});
</script>

<style scoped lang="scss">
.file-manager-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 16px;
}

.stats-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.stat-card {
  padding: 14px 16px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  cursor: pointer;
  transition: border-color 0.2s, box-shadow 0.2s;

  &:hover {
    border-color: var(--el-color-primary-light-5);
    box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
  }

  &__label {
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  &__value {
    margin: 6px 0 4px;
    font-size: 22px;
    font-weight: 700;
    color: var(--el-text-color-primary);
    line-height: 1.2;
  }

  &__sub {
    font-size: 12px;
    color: var(--el-text-color-placeholder);
  }
}

.manager-body {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}

.folder-panel {
  width: 268px;
  flex-shrink: 0;
}

.file-list-panel {
  flex: 1;
  min-width: 0;
}

.quick-nav {
  display: flex;
  flex-direction: column;
  gap: 4px;

  &__item {
    display: flex;
    align-items: center;
    justify-content: space-between;
    width: 100%;
    padding: 7px 10px;
    border: none;
    border-radius: 6px;
    background: transparent;
    color: var(--el-text-color-regular);
    font-size: 13px;
    text-align: left;
    cursor: pointer;
    transition: background-color 0.15s, color 0.15s;

    &:hover {
      background: var(--el-fill-color-light);
    }

    &.is-active {
      background: var(--el-color-primary-light-9);
      color: var(--el-color-primary);
      font-weight: 600;
    }
  }
}

.toolbar-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
}

.toolbar-filters,
.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.file-name-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.ext-tag {
  flex-shrink: 0;
  font-size: 10px;
  padding: 0 5px;
  height: 18px;
  line-height: 16px;
}

.file-name-link {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

@media (max-width: 1100px) {
  .stats-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .manager-body {
    flex-direction: column;
  }
  .folder-panel {
    width: 100%;
  }
}
</style>
