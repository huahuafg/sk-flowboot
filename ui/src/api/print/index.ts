import request from "@/utils/request";
import type { FileVersionVO, IdType } from "@/api/file/types";

export interface PrintTemplate {
  id?: IdType;
  templateCode: string;
  templateName: string;
  bizType?: string;
  engineType: "HTML_PDF" | "EXCEL";
  paperSize: "A4" | "A5" | "CUSTOM";
  paperWidthMm?: number;
  paperHeightMm?: number;
  orientation: "PORTRAIT" | "LANDSCAPE";
  templateContent?: string;
  /** 19 位雪花 ID 必须保持字符串传递避免 JS Number 精度截断 */
  excelFileGroupId?: string;
  watermarkRule?: string;
  qrCodeRule?: string;
  status?: number;
}

export const PrintAPI = {
  listTemplates(params: { keyword?: string; bizType?: string; current?: number; size?: number }) {
    return request<unknown, { records: PrintTemplate[]; total: number }>({
      url: "/api/v1/print/templates",
      method: "get",
      params,
    });
  },

  saveTemplate(data: PrintTemplate) {
    return request<unknown, PrintTemplate>({
      url: "/api/v1/print/templates",
      method: "post",
      data,
    });
  },

  deleteTemplate(id: IdType) {
    return request<unknown, boolean>({
      url: `/api/v1/print/templates/${id}`,
      method: "delete",
    });
  },

  previewBlob(data: { templateCode: string; bizId: IdType; bizType?: string; outputFormat?: string }) {
    return request({
      url: "/api/v1/print/preview",
      method: "post",
      data,
      responseType: "blob",
    });
  },

  archive(data: { templateCode: string; bizId: IdType; bizType?: string; outputFormat?: string }) {
    return request<unknown, FileVersionVO>({
      url: "/api/v1/print/archive",
      method: "post",
      data,
    });
  },
};
