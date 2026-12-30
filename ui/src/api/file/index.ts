import request from "@/utils/request";
import { computeFileSha256Incremental } from "@/utils/sha256";
import type {
  BizAttachmentVO,
  FileFolderVO,
  FileInfo,
  FilePreviewVO,
  FileStatsVO,
  FileUploadInitVO,
  FileVersionVO,
  IdType,
} from "./types";

function triggerBlobDownload(blob: Blob, fileName: string) {
  const a = document.createElement("a");
  const urlObject = window.URL.createObjectURL(blob);
  a.href = urlObject;
  a.download = fileName;
  a.click();
  window.URL.revokeObjectURL(urlObject);
}

const FileAPI = {
  /** 旧版单文件上传（兼容） */
  upload(formData: FormData, onProgress?: (percent: number) => void) {
    return request<unknown, FileInfo>({
      url: "/api/v1/files",
      method: "post",
      data: formData,
      headers: { "Content-Type": "multipart/form-data" },
      onUploadProgress: (progressEvent) => {
        if (progressEvent.total) {
          const percent = Math.round((progressEvent.loaded * 100) / progressEvent.total);
          onProgress?.(percent);
        }
      },
    });
  },

  /** 旧版文件上传（传入 File） */
  uploadFile(file: File) {
    const formData = new FormData();
    formData.append("file", file);
    return request<unknown, FileInfo>({
      url: "/api/v1/files",
      method: "post",
      data: formData,
      headers: { "Content-Type": "multipart/form-data" },
    });
  },

  /** 旧版删除文件 */
  delete(filePath?: string) {
    return request({
      url: "/api/v1/files",
      method: "delete",
      params: { filePath },
    });
  },

  /** 鉴权下载文件（已在 request 拦截器中拦截 application/json 业务错误） */
  download(url: string, fileName?: string) {
    return request({
      url,
      method: "get",
      responseType: "blob",
    }).then((res) => {
      const contentType = String(res.headers?.["content-type"] || "application/octet-stream");
      const blob = new Blob([res.data], { type: contentType });
      triggerBlobDownload(blob, fileName || "下载文件");
    });
  },
};

/** 通用文件中心 API（分片/秒传/断点续传/预签名直传/版本/DocOnline） */
export const FileCenterAPI = {
  initUpload(data: {
    sha256: string;
    fileSize: number;
    fileName: string;
    mimeType?: string;
    chunkSize?: number;
    folderId?: IdType;
    bizType?: string;
    bizId?: IdType;
    slotKey?: string;
  }) {
    return request<unknown, FileUploadInitVO>({
      url: "/api/v1/files/init",
      method: "post",
      data,
    });
  },

  getPresignedChunkUrl(uploadId: string, chunkIndex: number) {
    return request<unknown, { url: string }>({
      url: `/api/v1/files/${uploadId}/chunk-url`,
      method: "get",
      params: { chunkIndex },
    });
  },

  uploadChunk(uploadId: string, chunkIndex: number, chunk: Blob) {
    const formData = new FormData();
    formData.append("uploadId", uploadId);
    formData.append("chunkIndex", String(chunkIndex));
    formData.append("file", chunk);
    return request<unknown, void>({
      url: "/api/v1/files/chunk",
      method: "post",
      data: formData,
      headers: { "Content-Type": "multipart/form-data" },
    });
  },

  completeUpload(data: {
    uploadId: string;
    folderId?: IdType;
    bizType?: string;
    bizId?: IdType;
    slotKey?: string;
    changeSummary?: string;
  }) {
    return request<unknown, FileVersionVO>({
      url: "/api/v1/files/complete",
      method: "post",
      data,
    });
  },

  uploadDirect(
    file: File,
    options?: { folderId?: IdType; bizType?: string; bizId?: IdType; slotKey?: string }
  ) {
    const formData = new FormData();
    formData.append("file", file);
    return request<unknown, FileVersionVO>({
      url: "/api/v1/files/direct",
      method: "post",
      params: options,
      data: formData,
      headers: { "Content-Type": "multipart/form-data" },
    });
  },

  preview(fileGroupId: IdType) {
    return request<unknown, FilePreviewVO>({
      url: `/api/v1/files/${fileGroupId}/preview`,
      method: "get",
    });
  },

  edit(fileGroupId: IdType) {
    return request<unknown, FilePreviewVO>({
      url: `/api/v1/files/${fileGroupId}/edit`,
      method: "post",
    });
  },

  /** 主动从 DocOnline 同步最新编辑版本（编辑弹窗关闭或手动触发） */
  syncDocOnline(fileGroupId: IdType, documentId?: string) {
    return request<unknown, FileVersionVO>({
      url: `/api/v1/files/${fileGroupId}/doconline/sync`,
      method: "post",
      params: documentId ? { documentId } : undefined,
    });
  },

  /** 鉴权拉取 DIRECT_STREAM 二进制流并创建 Blob URL（调用方须在关闭时 revokeObjectURL） */
  async fetchAuthenticatedBlobUrl(url: string, fallbackMime?: string): Promise<string> {
    const res = await request({
      url,
      method: "get",
      responseType: "blob",
    });
    const rawMime = String(res.headers?.["content-type"] || "");
    const mime =
      rawMime && !rawMime.includes("octet-stream")
        ? rawMime
        : fallbackMime || rawMime || "application/octet-stream";
    const blob = new Blob([res.data], { type: mime });
    return window.URL.createObjectURL(blob);
  },

  /** 鉴权拉取二进制 Blob（统一走 blob 响应类型，确保 request.ts 的 401 刷新与 JSON 错误解析生效） */
  async fetchAuthenticatedBlob(url: string): Promise<Blob> {
    if (/^https?:\/\//i.test(url)) {
      const resp = await fetch(url);
      if (!resp.ok) {
        throw new Error(`加载文件失败 (${resp.status})`);
      }
      return await resp.blob();
    }
    const res = await request({
      url,
      method: "get",
      responseType: "blob",
    });
    return res.data instanceof Blob ? res.data : new Blob([res.data]);
  },

  /** 鉴权拉取二进制 ArrayBuffer（供 docx-preview / exceljs 等前端渲染器使用） */
  async fetchAuthenticatedArrayBuffer(url: string): Promise<ArrayBuffer> {
    const blob = await this.fetchAuthenticatedBlob(url);
    return await blob.arrayBuffer();
  },

  /** 鉴权拉取 UTF-8 文本内容（供 txt / md / json / csv 预览使用） */
  async fetchAuthenticatedText(url: string): Promise<string> {
    const buffer = await this.fetchAuthenticatedArrayBuffer(url);
    return new TextDecoder("utf-8").decode(buffer);
  },

  listVersions(fileGroupId: IdType) {
    return request<unknown, FileVersionVO[]>({
      url: `/api/v1/files/${fileGroupId}/versions`,
      method: "get",
    });
  },

  rollbackVersion(fileGroupId: IdType, versionId: IdType) {
    return request<unknown, FileVersionVO>({
      url: `/api/v1/files/${fileGroupId}/rollback/${versionId}`,
      method: "post",
    });
  },

  pageByFolder(params: {
    folderId?: IdType;
    keyword?: string;
    sourceScope?: string;
    category?: string;
    storageType?: string;
    current?: number;
    size?: number;
  }) {
    return request<unknown, { records: FileVersionVO[]; total: number }>({
      url: "/api/v1/files/folder",
      method: "get",
      params,
    });
  },

  stats() {
    return request<unknown, FileStatsVO>({
      url: "/api/v1/files/stats",
      method: "get",
    });
  },

  renameGroup(fileGroupId: IdType, name: string) {
    return request<unknown, FileVersionVO>({
      url: `/api/v1/files/group/${fileGroupId}/rename`,
      method: "put",
      params: { name },
    });
  },

  moveGroup(fileGroupId: IdType, folderId?: IdType | null) {
    return request<unknown, boolean>({
      url: `/api/v1/files/group/${fileGroupId}/move`,
      method: "put",
      params: folderId ? { folderId } : undefined,
    });
  },

  batchDelete(fileGroupIds: IdType[]) {
    return request<unknown, number>({
      url: "/api/v1/files/batch-delete",
      method: "post",
      data: fileGroupIds,
    });
  },

  deleteGroup(fileGroupId: IdType) {
    return request<unknown, boolean>({
      url: `/api/v1/files/group/${fileGroupId}`,
      method: "delete",
    });
  },

  batchDownloadZip(data: {
    fileGroupIds?: IdType[];
    bizType?: string;
    bizId?: IdType;
    slotKey?: string;
    zipName?: string;
  }) {
    return request({
      url: "/api/v1/files/batch-download",
      method: "post",
      data,
      responseType: "blob",
    }).then((res) => {
      const blob = new Blob([res.data], { type: "application/zip" });
      triggerBlobDownload(blob, `${data.zipName || "attachments"}.zip`);
    });
  },
};

/** 业务附件编排 API */
export const BizAttachmentAPI = {
  list(bizType: string, bizId: IdType, slotKey?: string) {
    return request<unknown, BizAttachmentVO[]>({
      url: "/api/v1/attachments",
      method: "get",
      params: { bizType, bizId, slotKey },
    });
  },

  bind(data: { bizType: string; bizId: IdType; slotKey?: string; fileGroupIds: IdType[] }) {
    return request<unknown, void>({
      url: "/api/v1/attachments/bind",
      method: "post",
      data,
    });
  },

  reorder(data: { bizType: string; bizId: IdType; slotKey?: string; attachmentIds: IdType[] }) {
    return request<unknown, void>({
      url: "/api/v1/attachments/reorder",
      method: "put",
      data,
    });
  },

  unbind(attachmentId: IdType) {
    return request<unknown, boolean>({
      url: `/api/v1/attachments/${attachmentId}`,
      method: "delete",
    });
  },
};

/** 目录树 API */
export const FileFolderAPI = {
  tree(ownerType?: string, ownerId?: IdType) {
    return request<unknown, FileFolderVO[]>({
      url: "/api/v1/file-folders/tree",
      method: "get",
      params: { ownerType, ownerId },
    });
  },

  create(data: { parentId?: IdType; folderName: string; ownerType?: string; ownerId?: IdType }) {
    return request<unknown, FileFolderVO>({
      url: "/api/v1/file-folders",
      method: "post",
      data,
    });
  },

  rename(folderId: IdType, folderName: string) {
    return request<unknown, boolean>({
      url: `/api/v1/file-folders/${folderId}/rename`,
      method: "put",
      params: { folderName },
    });
  },

  delete(folderId: IdType) {
    return request<unknown, boolean>({
      url: `/api/v1/file-folders/${folderId}`,
      method: "delete",
    });
  },
};

/** 增量流式计算文件 SHA-256（Web Worker 优先，兼容非 HTTPS 内网环境） */
export async function computeFileSha256(file: File): Promise<string> {
  return computeFileSha256Incremental(file);
}

/**
 * 通用分片并发上传（支持秒传 + 断点续传 + 预签名直传 + Long 字符串安全转换）
 */
export async function uploadFileWithChunks(
  file: File,
  options?: {
    folderId?: IdType;
    bizType?: string;
    bizId?: IdType;
    slotKey?: string;
    concurrency?: number;
    onProgress?: (percent: number) => void;
  }
): Promise<FileVersionVO> {
  const sha256 = await computeFileSha256(file);
  const initRes = await FileCenterAPI.initUpload({
    sha256,
    fileSize: file.size,
    fileName: file.name,
    mimeType: file.type || "application/octet-stream",
    folderId: options?.folderId,
    bizType: options?.bizType,
    bizId: options?.bizId,
    slotKey: options?.slotKey,
  });

  if (initRes.instant && initRes.file) {
    options?.onProgress?.(100);
    return initRes.file;
  }

  const uploadId = initRes.uploadId!;
  // 强制 Number 转换：后端 Long 序列化为字符串，防 start + chunkSize 变成字符串拼接
  const chunkSize = Number(initRes.chunkSize) || 5 * 1024 * 1024;
  const totalChunks = Number(initRes.totalChunks) || Math.ceil(file.size / chunkSize) || 1;
  if (!Number.isFinite(chunkSize) || chunkSize <= 0 || !Number.isFinite(totalChunks) || totalChunks <= 0) {
    throw new Error("无效的分片配置参数");
  }

  const uploadedSet = new Set((initRes.uploadedChunks || []).map((n) => Number(n)));
  const pendingIndices: number[] = [];
  for (let i = 0; i < totalChunks; i++) {
    if (!uploadedSet.has(i)) {
      pendingIndices.push(i);
    }
  }

  let doneCount = uploadedSet.size;
  options?.onProgress?.(Math.round((doneCount * 100) / totalChunks));

  const usePresigned = initRes.uploadMode === "PRESIGNED";
  const presignedMap = initRes.presignedChunkUrls || {};
  const concurrency = Math.max(1, Math.min(options?.concurrency ?? 3, 5));
  let cursor = 0;

  async function uploadSingleChunk(idx: number, blob: Blob) {
    if (usePresigned) {
      try {
        let putUrl = presignedMap[idx];
        if (!putUrl) {
          const urlRes = await FileCenterAPI.getPresignedChunkUrl(uploadId, idx);
          putUrl = urlRes.url;
        }
        const putResp = await fetch(putUrl, {
          method: "PUT",
          body: blob,
        });
        if (putResp.ok) {
          return;
        }
      } catch {
        // 直传受跨域或网络策略阻断时平滑回退至应用网关分片接口
      }
    }
    await FileCenterAPI.uploadChunk(uploadId, idx, blob);
  }

  async function worker() {
    while (cursor < pendingIndices.length) {
      const idx = pendingIndices[cursor++];
      const start = idx * chunkSize;
      const end = Math.min(file.size, start + chunkSize);
      await uploadSingleChunk(idx, file.slice(start, end));
      doneCount++;
      options?.onProgress?.(Math.min(99, Math.round((doneCount * 100) / totalChunks)));
    }
  }
  await Promise.all(Array.from({ length: concurrency }, () => worker()));

  const result = await FileCenterAPI.completeUpload({
    uploadId,
    folderId: options?.folderId,
    bizType: options?.bizType,
    bizId: options?.bizId,
    slotKey: options?.slotKey,
  });
  options?.onProgress?.(100);
  return result;
}

export default FileAPI;
export * from "./types";
