/** SSE 事件名常量，与后端 SseTopics.java 一一对应 */
export const SseTopics = {
  /** 字典变更事件 */
  DICT: "dict",
  /** 在线用户数事件 */
  ONLINE_USERS: "online-users",
  /** 系统消息事件 */
  SYSTEM: "system",
  /** 心跳事件 */
  PING: "ping",
  /** 通知事件 */
  NOTICE: "notice",
  /** 通知撤回事件 */
  NOTICE_REVOKE: "notice-revoke",

  /* ==================== 流程相关事件（P3 改造） ==================== */

  /** 流程状态变更事件（审批通过/驳回/终止/撤销） */
  FLOW_STATUS: "flow-status",
  /** 待办任务到达事件 */
  FLOW_TODO_ARRIVED: "flow-todo-arrived",
  /** 流程终态通知事件 */
  FLOW_COMPLETED: "flow-completed",
  /** 文档协同新版本通知事件 */
  FILE_VERSION_UPDATED: "file-version-updated",
  /** 通用消息中心默认推送主题 */
  SYSTEM_MESSAGE: "system-message",
} as const;

export type SseTopic = (typeof SseTopics)[keyof typeof SseTopics];

/* ==================== 流程 SSE 事件数据类型 ==================== */

/** 流程状态变更事件 payload */
export interface FlowStatusEvent {
  flowCode: string;
  flowName: string;
  instanceId: string;
  businessId: string;
  businessLabel: string;
  /** APPROVED / REJECTED / TERMINATED / REVOKED */
  actionType: string;
  /** 中文动作描述 */
  actionText: string;
  /** 操作人显示名 */
  operatorName: string;
  /** 审批意见 */
  message?: string;
  /** 事件发生时间戳 */
  timestamp: number;
}

/** 待办任务到达事件 payload（审批通过后推送给下一节点处理人） */
export interface TodoArrivedEvent {
  /** 站内消息ID */
  messageId: string;
  flowCode: string;
  flowName: string;
  instanceId: string;
  nodeName: string;
  title: string;
  content: string;
  /** 事件发生时间戳 */
  timestamp: number;
}
