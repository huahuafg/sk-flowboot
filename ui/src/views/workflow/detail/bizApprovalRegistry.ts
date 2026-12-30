import type { AxiosPromise } from "axios";
import {
  approveLeave,
  revokeLeave,
  terminateLeave,
  transferLeave,
  delegateLeave,
  addSignLeave,
  reductionLeave,
} from "@/api/workflow";
import { resolveFlowBinding, lookupByBinding, type FlowBizBinding } from "../bizFlowResolver";

/**
 * ============================================================
 *  业务审批操作注册表
 * ============================================================
 *
 *  每个业务可以有自己的审批接口（审批时同步更新业务单据状态）。
 *  未注册的业务回退到通用流程接口（仅更新流程，不回写业务表）。
 *
 *  注册表 key 与业务卡片注册表一致，以「业务主表名」为准：
 *  - 一表一流程（大多数情况）：key = 主表名
 *  - 一表多流程：key = "主表名::bizType"（精确匹配优先）
 *
 *  新增业务流程接入步骤：
 *  1. 后端提供专用审批 Controller（7 个动作），确保同步业务单据状态
 *  2. 在 @/api/workflow 中新增对应 API 函数
 *  3. 下方 BIZ_APPROVAL_REGISTRY 中以主表名注册即可
 */

/** 业务审批接口集合 */
export interface BizApprovalApis {
  approve?: (bizId: string | number, data: any) => AxiosPromise;
  revoke?: (bizId: string | number, data: any) => AxiosPromise;
  terminate?: (bizId: string | number, data: any) => AxiosPromise;
  transfer?: (bizId: string | number, data: any) => AxiosPromise;
  delegate?: (bizId: string | number, data: any) => AxiosPromise;
  addSign?: (bizId: string | number, data: any) => AxiosPromise;
  reduction?: (bizId: string | number, data: any) => AxiosPromise;
}

/**
 * 业务审批注册表 —— key = 主表名（一表多流程用 "主表::bizType"）
 */
export const BIZ_APPROVAL_REGISTRY: Record<string, BizApprovalApis> = {
  /** 请假业务：专用接口会同步 biz_leave_request.status */
  biz_leave_request: {
    approve: approveLeave,
    revoke: revokeLeave,
    terminate: terminateLeave,
    transfer: transferLeave,
    delegate: delegateLeave,
    addSign: addSignLeave,
    reduction: reductionLeave,
  },
  // ----------------------------------------------------------
  // 一表多流程示例（与业务卡片注册表保持相同 key 规则）：
  // "biz_expense::major": { approve: approveExpense, ... },
  // biz_expense: { approve: approveExpense, ... },
  // ----------------------------------------------------------
};

/**
 * 根据流程编码异步解析业务审批接口集合（找不到返回 {}，回退通用接口）
 */
export async function getBizApprovalApisByFlowCode(flowCode: string): Promise<BizApprovalApis> {
  if (!flowCode) return {};
  const binding: FlowBizBinding | null = await resolveFlowBinding(flowCode);
  return lookupByBinding(BIZ_APPROVAL_REGISTRY, binding) || {};
}
