import type { Component } from "vue";
import type { AxiosPromise } from "axios";
import { getLeaveByInstanceId } from "@/api/workflow";
import LeaveBizCard from "./components/LeaveBizCard.vue";
import { resolveFlowBinding, lookupByBinding, type FlowBizBinding } from "../bizFlowResolver";

/**
 * ============================================================
 *  业务卡片注册表（详情页左侧业务卡片动态化）
 * ============================================================
 *
 *  注册表 key = 业务主表名（如 biz_leave_request），与流程编码解耦：
 *  - 一表一流程（大多数情况）：key = 主表名
 *  - 一表多流程：key = "主表名::bizType"（bizType 为流程绑定配置的
 *    「业务类型标识」，在流程设计器-绑定表单中配置）
 *
 *  新增业务流程接入步骤（无需修改通用详情页代码）：
 *  1. 在 @/api/workflow 中新增业务查询接口（按流程实例ID查询）
 *     例：export function getExpenseByInstanceId(instanceId): AxiosPromise
 *  2. 在 ./components/ 下新增业务卡片组件 XXXBizCard.vue
 *     组件 props 约定：{ bizData: any, fieldPermissions: Record<string, any> }
 *  3. 下方 BIZ_CARD_REGISTRY 中以主表名注册即可
 *
 *  字段权限控制：在流程设计器节点「字段权限」Tab 中配置，
 *  权限值：edit(可编辑) / readonly(只读) / hidden(隐藏)
 */

/** 业务卡片元信息 */
export interface BizCardMeta {
  /** 业务主表名（注册表 key，冗余记录便于调试） */
  mainTable: string;
  /** 业务卡片标题（显示在卡片头部） */
  title: string;
  /** 按流程实例ID查询业务数据的 API */
  fetchByInstanceId: (instanceId: string | number) => AxiosPromise;
  /** 业务卡片 Vue 组件 */
  component: Component;
  /** 单据状态映射（可选，若业务自定义状态则覆盖） */
  bizStatusMap?: Record<number | string, { label: string; type: string }>;
  /** 发起页表单类型（可选；发起页据此渲染业务表单，缺省为通用表单） */
  startFormKind?: string;
  /** 发起页提交后跳转路由（可选，仅直达表单模式使用） */
  startRedirect?: string;
  /** 下一步节点预览变量（可选，从流程实例信息提取业务变量，如请假天数） */
  previewVariables?: (instanceInfo: any) => Record<string, any>;
}

/**
 * 业务卡片注册表 —— key = 主表名（一表多流程用 "主表::bizType"）
 * 新增业务只需在这里添加一行，详情页/发起页自动适配
 */
export const BIZ_CARD_REGISTRY: Record<string, BizCardMeta> = {
  /** 请假业务（主表 biz_leave_request） */
  biz_leave_request: {
    mainTable: "biz_leave_request",
    title: "请假申请单",
    fetchByInstanceId: getLeaveByInstanceId,
    component: LeaveBizCard,
    startFormKind: "leave",
    startRedirect: "/workflow/leave",
    previewVariables: (info) => ({ days: info?.variable?.days }),
    bizStatusMap: {
      0: { label: "草稿", type: "info" },
      1: { label: "审批中", type: "warning" },
      2: { label: "已通过", type: "success" },
      3: { label: "已驳回", type: "danger" },
      4: { label: "已撤销", type: "info" },
      5: { label: "已终止", type: "danger" },
    },
  },
  // ----------------------------------------------------------
  // 一表多流程示例：biz_expense 表绑定「日常报销」和「大额报销」两个流程，
  // 大额流程在设计器绑定表单时配置业务类型标识 major，则注册为：
  // ----------------------------------------------------------
  // "biz_expense::major": {
  //   mainTable: "biz_expense",
  //   title: "大额报销申请单",
  //   fetchByInstanceId: getExpenseByInstanceId,
  //   component: () => import("./components/ExpenseBizCard.vue"),
  // },
  // 日常报销流程未配 bizType，回退命中下方主表缺省条目：
  // biz_expense: {
  //   mainTable: "biz_expense",
  //   title: "报销申请单",
  //   fetchByInstanceId: getExpenseByInstanceId,
  //   component: () => import("./components/ExpenseBizCard.vue"),
  // },
};

/**
 * 根据流程编码异步解析业务卡片元信息（通过主表绑定查找，找不到返回 null）
 */
export async function getBizCardMetaByFlowCode(flowCode: string): Promise<BizCardMeta | null> {
  if (!flowCode) return null;
  const binding: FlowBizBinding | null = await resolveFlowBinding(flowCode);
  return lookupByBinding(BIZ_CARD_REGISTRY, binding);
}

/**
 * 获取已注册的所有主表名列表（用于调试/文档）
 */
export function listRegisteredMainTables(): string[] {
  return Object.keys(BIZ_CARD_REGISTRY);
}
