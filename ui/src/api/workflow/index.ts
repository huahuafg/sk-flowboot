import request from "@/utils/request";
import type { AxiosPromise } from "axios";

/**
 * 流程审批相关接口（自研业务页，统一宿主风格）
 */

/** 流程任务项（待办/已办列表行数据，后端字段兼容驼峰与下划线） */
export interface FlowTaskItem {
  id: string;
  instanceId?: string;
  instance_id?: string;
  bizTitle?: string;
  flowName?: string;
  businessLabel?: string;
  nodeCode?: string;
  nodeName?: string;
  node_name?: string;
  nodeType?: number;
  skipType?: string;
  message?: string;
  approver?: string;
  createBy?: string;
  createTime?: string;
  updateTime?: string;
  update_time?: string;
  [key: string]: unknown;
}

/** 发起流程 */
export function startFlow(data: any): AxiosPromise {
  return request({ url: "/api/v1/flow/start", method: "post", data });
}

/** 取下一个流程编码（F-yyyyMM-xxxxx，月度序列，每月从00001重置） */
export function nextFlowCode(): AxiosPromise<string> {
  return request({ url: "/api/v1/flow/code/next-flow", method: "get" });
}

/** 审批(通过/退回) */
export function approveFlow(data: any): AxiosPromise {
  return request({ url: "/api/v1/flow/approve", method: "post", data });
}

/** 撤销 */
export function revokeFlow(data: any): AxiosPromise {
  return request({ url: "/api/v1/flow/revoke", method: "post", data });
}

/** 转办 */
export function transferFlow(data: any): AxiosPromise {
  return request({ url: "/api/v1/flow/transfer", method: "post", data });
}

/** 委派 */
export function delegateFlow(data: any): AxiosPromise {
  return request({ url: "/api/v1/flow/delegate", method: "post", data });
}

/** 加签 */
export function addSignFlow(data: any): AxiosPromise {
  return request({ url: "/api/v1/flow/add-sign", method: "post", data });
}

/** 减签 */
export function reductionFlow(data: any): AxiosPromise {
  return request({ url: "/api/v1/flow/reduction", method: "post", data });
}

/** 终止流程 */
export function terminateFlow(data: any): AxiosPromise {
  return request({ url: "/api/v1/flow/terminate", method: "post", data });
}

/** 我的待办 */
export function listTodo() {
  return request<unknown, FlowTaskItem[]>({ url: "/api/v1/flow/todo", method: "get" });
}

/** 我的已办 */
export function listDone() {
  return request<unknown, FlowTaskItem[]>({ url: "/api/v1/flow/done", method: "get" });
}

/** 抄送给我的 */
export function listCarbonCopyMe(): AxiosPromise {
  return request({ url: "/api/v1/flow/cc/me", method: "get" });
}

/** [管理员] 全量流程实例列表 */
export function listInstances(): AxiosPromise {
  return request({ url: "/api/v1/flow/admin/instances", method: "get" });
}

/** [管理员] 重置流程实例：删除流程数据，保留业务表单 */
export function adminResetInstance(instanceId: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/admin/instances/${instanceId}/reset`, method: "post" });
}

/** 已发布流程定义列表 */
export function listDefinitions(): AxiosPromise {
  return request({ url: "/api/v1/flow/definitions", method: "get" });
}

/** 查询当前用户是否有权限发起的流程定义列表 */
export function listAuthorizedDefinitions(): AxiosPromise {
  return request({ url: "/api/v1/flow/definitions/authorized", method: "get" });
}

/** 查询当前用户是否有权限发起指定流程 */
export function checkStartPermission(flowCode: string): AxiosPromise {
  return request({ url: "/api/v1/flow/start-permission", method: "get", params: { flowCode } });
}

/** 流程实例详情 */
export function getInstanceDetail(instanceId: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/instance/${instanceId}`, method: "get" });
}

/** 流程审批轨迹 */
export function getInstanceTrace(instanceId: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/instance/${instanceId}/trace`, method: "get" });
}

/** 流程实例可视化流程图数据 */
export function getInstanceChart(instanceId: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/instance/${instanceId}/chart`, method: "get" });
}

/** 审批通过后下一步节点信息 */
export function getNextNodeInfo(instanceId: number | string, nodeCode?: string): AxiosPromise {
  return request({
    url: `/api/v1/flow/instance/${instanceId}/next-nodes`,
    method: "get",
    params: { nodeCode },
  });
}

/** 预览下一步节点及处理人（通用接口，提交前/详情页均可调用） */
export function previewNextNodes(data: {
  flowCode: string;
  nodeCode?: string;
  instanceId?: string | number;
  variables?: Record<string, any>;
}): AxiosPromise {
  return request({ url: "/api/v1/flow/preview-next-nodes", method: "post", data });
}

/** 节点字段权限 */
export function listFieldPermission(flowCode: string, nodeCode: string): AxiosPromise {
  return request({
    url: "/api/v1/flow/field-permission",
    method: "get",
    params: { flowCode, nodeCode },
  });
}

/* ==================== 流程-表单绑定 / 字段清单（表驱动） ==================== */

/** 列出业务表（供「绑定表单」选择主表，已排除系统表） */
export function getFlowTables(): AxiosPromise {
  return request({ url: "/api/v1/flow/form/tables", method: "get" });
}

/** 读取某表所有列（表.列 + 注释 + MySQL 类型 + 主键/审计标记） */
export function getFlowColumns(table: string): AxiosPromise {
  return request({ url: "/api/v1/flow/form/columns", method: "get", params: { table } });
}

/** 驳回预览：退回目标节点 + 一票否决影响范围（哪些待办将被作废） */
export function getRejectPreview(instanceId: string, taskId?: string | null): AxiosPromise {
  return request({
    url: `/api/v1/flow/instance/${instanceId}/reject-preview`,
    method: "get",
    params: taskId ? { taskId } : undefined,
  });
}

/** 获取 flow 的绑定配置 + 字段清单 */
export function getFlowConfig(flowCode: string): AxiosPromise {
  return request({ url: `/api/v1/flow/form/${flowCode}/config`, method: "get" });
}

/** 按业务主表(+业务类型标识)解析绑定的流程编码（一表多流程时 bizType 必传） */
export function resolveFlowByMainTable(mainTable: string, bizType?: string): AxiosPromise<string> {
  return request({ url: "/api/v1/flow/form/resolve-flow", method: "get", params: { mainTable, bizType } });
}

/** 保存 flow 绑定配置 + 字段清单（主表必填） */
export function saveFlowConfig(flowCode: string, data: any): AxiosPromise {
  return request({ url: `/api/v1/flow/form/${flowCode}/config`, method: "post", data });
}

/** 删除 flow 的绑定配置及字段清单 */
export function deleteFlowConfig(flowCode: string): AxiosPromise {
  return request({ url: `/api/v1/flow/form/${flowCode}/config`, method: "delete" });
}

/** 该 flow 的可配字段清单（供「字段权限」Tab / 运行态动态表单） */
export function getFlowFields(flowCode: string): AxiosPromise {
  return request({ url: `/api/v1/flow/form/${flowCode}/fields`, method: "get" });
}

/**
 * 请假申请业务接口（流程引擎集成演示）
 */

/** 发起请假流程 */
export function startLeaveFlow(data: any): AxiosPromise {
  return request({ url: "/api/v1/leave/start", method: "post", data });
}

/** 保存请假草稿 */
export function saveLeaveDraft(data: any): AxiosPromise {
  return request({ url: "/api/v1/leave/draft", method: "post", data });
}

/** 查询请假详情 */
export function getLeaveDetail(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/leave/${id}`, method: "get" });
}

/** 根据流程实例ID查询请假单 */
export function getLeaveByInstanceId(instanceId: number | string): AxiosPromise {
  return request({ url: `/api/v1/leave/instance/${instanceId}`, method: "get" });
}

/** 我的请假单列表 */
export function listMyLeaves(pageNum = 1, pageSize = 10): AxiosPromise {
  return request({ url: "/api/v1/leave/my-list", method: "get", params: { pageNum, pageSize } });
}

/** 请假专用：审批(通过/驳回) - 自动同步单据状态 */
export function approveLeave(leaveId: number | string, data: any): AxiosPromise {
  return request({ url: `/api/v1/leave/approve/${leaveId}`, method: "post", data });
}

/** 请假专用：驳回至指定节点 - 自动同步单据状态 */
export function revokeLeave(leaveId: number | string, data: any): AxiosPromise {
  return request({ url: `/api/v1/leave/revoke/${leaveId}`, method: "post", data });
}

/** 请假专用：终止流程 - 自动同步单据状态 */
export function terminateLeave(leaveId: number | string, data: any): AxiosPromise {
  return request({ url: `/api/v1/leave/terminate/${leaveId}`, method: "post", data });
}

/** 请假专用：转办 */
export function transferLeave(leaveId: number | string, data: any): AxiosPromise {
  return request({ url: `/api/v1/leave/transfer/${leaveId}`, method: "post", data });
}

/** 请假专用：委派 */
export function delegateLeave(leaveId: number | string, data: any): AxiosPromise {
  return request({ url: `/api/v1/leave/delegate/${leaveId}`, method: "post", data });
}

/** 请假专用：加签 */
export function addSignLeave(leaveId: number | string, data: any): AxiosPromise {
  return request({ url: `/api/v1/leave/add-sign/${leaveId}`, method: "post", data });
}

/** 请假专用：减签 */
export function reductionLeave(leaveId: number | string, data: any): AxiosPromise {
  return request({ url: `/api/v1/leave/reduction/${leaveId}`, method: "post", data });
}

/**
 * 流程定义管理接口
 */

/** 流程定义列表（含未发布） */
export function listDefAll(keyword?: string): AxiosPromise {
  return request({ url: "/api/v1/flow/def/list", method: "get", params: { keyword } });
}

/** 流程定义详情 */
export function getDefDetail(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/def/${id}`, method: "get" });
}

/** 发布流程定义 */
export function publishDef(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/def/${id}/publish`, method: "put" });
}

/** 取消发布流程定义 */
export function unPublishDef(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/def/${id}/unpublish`, method: "put" });
}

/** 查询流程定义下运行中的实例数量 */
export function countRunningDefInstances(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/def/${id}/running-count`, method: "get" });
}

/** 激活流程定义 */
export function activeDef(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/def/${id}/active`, method: "put" });
}

/** 挂起流程定义 */
export function inactiveDef(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/def/${id}/inactive`, method: "put" });
}

/** 复制流程定义 */
export function copyDef(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/def/${id}/copy`, method: "post" });
}

/** 删除流程定义 */
export function removeDef(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/def/${id}`, method: "delete" });
}

/** 导出流程定义JSON */
export function exportDefJson(id: number | string): AxiosPromise {
  return request({ url: `/api/v1/flow/def/${id}/export`, method: "get" });
}
