import { computed, type Ref } from "vue";

/**
 * 流程审批操作按钮权限
 *
 * 依据当前节点扩展属性中的 new_tabs1（设计器「按钮权限」Tab 复选框）过滤审批操作区按钮。
 *
 * new_tabs1 值 = 勾选项 value 数组或逗号拼接串（设计器复选框存数组，历史数据可能为字符串），例如：
 *   ["3","4"] / "3,4"  → 勾选了「是否能转办(3)」「是否能抄送(4)」
 *
 * 规则（配置了什么显示什么，没配置的不出现）：
 *   默认操作（始终显示，不可配置）：
 *     approve        审批通过
 *     reject         驳回
 *     rejectToNode   驳回至指定节点
 *   配置项（勾选才显示）：
 *     2 是否能委托        → delegate
 *     3 是否能转办        → transfer
 *     4 是否能抄送        → 非审批动作按钮，不生成审批按钮
 *     6 是否能加签        → addSign
 *     7 是否能减签        → reduction
 *     8 是否能终止流程    → terminate（敏感操作，默认隐藏，仅在明确授权的节点勾选）
 *   历史值兼容："1"（弹窗选人）、"5"（显示退回）已废弃，忽略。
 *
 *  未配置/配置为空 → 仅显示 3 个默认操作。
 */

export type OpTypeValue =
  | "approve"
  | "reject"
  | "rejectToNode"
  | "transfer"
  | "delegate"
  | "addSign"
  | "reduction"
  | "terminate";

export interface OpOption {
  label: string;
  value: OpTypeValue;
}

/** new_tabs1 配置值 → 对应的审批操作 */
const VALUE_TO_OPS: Record<string, OpTypeValue[]> = {
  "2": ["delegate"],
  "3": ["transfer"],
  "6": ["addSign"],
  "7": ["reduction"],
  "8": ["terminate"],
  // "4"（抄送）为非审批动作，不生成审批按钮
  // "1"（弹窗选人）、"5"（显示退回）为历史废弃值，忽略
};

/** 默认操作：始终显示，不依赖配置 */
const ALWAYS_OPS: OpTypeValue[] = ["approve", "reject", "rejectToNode"];

const ALL_OPTIONS: OpOption[] = [
  { label: "审批通过", value: "approve" },
  { label: "驳回", value: "reject" },
  { label: "驳回至指定节点", value: "rejectToNode" },
  { label: "转办", value: "transfer" },
  { label: "委派", value: "delegate" },
  { label: "加签", value: "addSign" },
  { label: "减签", value: "reduction" },
  { label: "终止流程", value: "terminate" },
];

/** 解析 new_tabs1 勾选值（兼容数组 / 逗号拼接串两种历史格式） */
function splitChecked(raw: unknown): string[] {
  if (raw == null) return [];
  if (Array.isArray(raw)) {
    return raw.map((s) => String(s).trim()).filter(Boolean);
  }
  return String(raw)
    .split(/[,，;；]/)
    .map((s) => s.trim())
    .filter(Boolean);
}

/**
 * @param nodeExt 当前节点扩展属性 Map（实例详情接口的 currentNodeExt）
 * @returns opOptions 过滤后的审批按钮列表
 */
export function useButtonPermission(nodeExt: Ref<Record<string, any>>) {
  const selectedOps = computed<Set<OpTypeValue>>(() => {
    // 默认操作始终包含
    const set = new Set<OpTypeValue>(ALWAYS_OPS);
    const checked = splitChecked(nodeExt.value?.new_tabs1);
    for (const v of checked) {
      const ops = VALUE_TO_OPS[v];
      if (ops) ops.forEach((op) => set.add(op));
    }
    return set;
  });

  const opOptions = computed<OpOption[]>(() =>
    ALL_OPTIONS.filter((o) => selectedOps.value.has(o.value))
  );

  /** 当前操作类型是否被允许（被过滤则需回退到 approve）*/
  function isOpAllowed(op: OpTypeValue): boolean {
    return selectedOps.value.has(op);
  }

  return { selectedOps, opOptions, isOpAllowed };
}
