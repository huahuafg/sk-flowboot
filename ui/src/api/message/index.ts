import request from "@/utils/request";
import type { IdType } from "@/api/file/types";

export interface SysMessage {
  id: IdType;
  eventCode: string;
  bizType: string;
  bizId: string;
  title: string;
  content: string;
  receiverId: IdType;
  receiverName: string;
  senderName: string;
  isRead: number;
  readTime?: string;
  createTime: string;
}

export interface SysMessageTemplate {
  id?: IdType;
  templateCode: string;
  templateName: string;
  channels: string;
  titleTemplate: string;
  contentTemplate: string;
  sseTopic?: string;
  status?: number;
}

export interface SysMessageDelivery {
  id: IdType;
  eventId: string;
  eventCode: string;
  channel: string;
  receiverId: IdType;
  title: string;
  status: "PENDING" | "SUCCESS" | "SKIPPED" | "FAILED" | "DEAD";
  retryCount: number;
  errorMessage?: string;
  createTime: string;
}

export const MessageCenterAPI = {
  listMessages(params: { current?: number; size?: number; isRead?: number }) {
    return request<unknown, { records: SysMessage[]; total: number }>({
      url: "/api/v1/messages",
      method: "get",
      params,
    });
  },

  unreadCount() {
    return request<unknown, { count: number }>({
      url: "/api/v1/messages/unread-count",
      method: "get",
    });
  },

  markRead(ids: IdType[]) {
    return request<unknown, boolean>({
      url: "/api/v1/messages/read",
      method: "put",
      data: ids,
    });
  },

  markAllRead() {
    return request<unknown, boolean>({
      url: "/api/v1/messages/read-all",
      method: "put",
    });
  },

  listTemplates() {
    return request<unknown, SysMessageTemplate[]>({
      url: "/api/v1/messages/templates",
      method: "get",
    });
  },

  saveTemplate(data: SysMessageTemplate) {
    return request<unknown, SysMessageTemplate>({
      url: "/api/v1/messages/templates",
      method: "post",
      data,
    });
  },

  deleteTemplate(id: IdType) {
    return request<unknown, boolean>({
      url: `/api/v1/messages/templates/${id}`,
      method: "delete",
    });
  },

  listDeliveries(params: { status?: string; current?: number; size?: number }) {
    return request<unknown, { records: SysMessageDelivery[]; total: number }>({
      url: "/api/v1/messages/deliveries",
      method: "get",
      params,
    });
  },

  retryDelivery(deliveryId: IdType) {
    return request<unknown, boolean>({
      url: `/api/v1/messages/deliveries/${deliveryId}/retry`,
      method: "post",
    });
  },
};
