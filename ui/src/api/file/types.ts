/**
 * File 文件上传与通用文件中心类型定义
 * 注意：后端 JacksonConfig 将所有 Long（含 19 位雪花 ID）序列化为字符串，
 * 因此所有主键/雪花 ID 字段统一使用 IdType (string | number)，严禁转为 JS Number 截断精度。
 */

export type IdType = string | number;

/** 兼容旧版文件信息 */
export interface FileInfo {
  /** 文件名称 */
  name: string;
  /** 文件URL */
  url: string;
}

/** 文件版本信息 */
export interface FileVersionVO {
  versionId: IdType;
  fileGroupId: IdType;
  versionNo: number;
  parentVersionId?: IdType;
  objectId: IdType;
  originalName: string;
  ext: string;
  fileSize: number | string;
  mimeType: string;
  sha256: string;
  storageType: string;
  sourceType: "UPLOAD" | "DOCONLINE_EDIT" | "PRINT" | "ROLLBACK";
  changeSummary?: string;
  folderId?: IdType;
  folderName?: string;
  isLatest: number;
  createBy?: IdType;
  uploaderName?: string;
  bizType?: string;
  bizId?: IdType;
  bizLabel?: string;
  canModify?: boolean;
  createTime?: string;
  downloadUrl: string;
  previewUrl: string;
}

/** 文件管理存储概览统计 */
export interface FileStatsVO {
  totalFiles: number;
  totalLogicalSize: number;
  totalPhysicalSize: number;
  savedSize: number;
  bizAttachmentCount: number;
  folderFileCount: number;
  storageCounts: Record<string, number>;
  isManager: boolean;
}

/** 分片上传预检响应 */
export interface FileUploadInitVO {
  instant: boolean;
  uploadId?: string;
  /** 后端 Long 可能序列化为字符串，调用方必须 Number(chunkSize) 后再运算 */
  chunkSize?: number | string;
  totalChunks?: number | string;
  uploadedChunks?: number[];
  storageType?: string;
  uploadMode?: "SERVER" | "PRESIGNED";
  presignedChunkUrls?: Record<number, string>;
  file?: FileVersionVO;
}

/** 业务附件展示对象 */
export interface BizAttachmentVO {
  attachmentId: IdType;
  bizType: string;
  bizId: IdType;
  slotKey: string;
  fileGroupId: IdType;
  sortOrder: number;
  originalName: string;
  ext: string;
  fileSize: number | string;
  mimeType: string;
  versionNo: number;
  sourceType: string;
  storageType: string;
  downloadUrl: string;
  previewUrl: string;
  createBy?: IdType;
  uploaderName?: string;
  canModify?: boolean;
  createTime?: string;
}

/** 文件预览/编辑会话响应 */
export interface FilePreviewVO {
  mode: "DIRECT_STREAM" | "PRESIGNED" | "DOCONLINE" | "CLIENT_OFFICE" | "UNSUPPORTED";
  url: string;
  fileName: string;
  ext: string;
  mimeType: string;
  documentId?: string;
  editable: boolean;
  watermarkText?: string;
}

/** 目录树节点 */
export interface FileFolderVO {
  id: IdType;
  parentId: IdType;
  treePath: string;
  folderName: string;
  ownerType: "SYS" | "DEPT" | "USER";
  ownerId: IdType;
  sortOrder: number;
  children: FileFolderVO[];
}
