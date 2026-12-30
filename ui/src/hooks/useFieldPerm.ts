import type { Ref } from "vue";

/**
 * 流程节点字段权限公共解析钩子
 *
 * 流程设计器「字段权限」Tab 以「表.列」为 key（节点 ext 中存为 fp_+表.列），
 * 后端 GET /api/v1/flow/field-permission 按 flowCode+nodeCode 返回权限 Map。
 * 任意业务表单卡片组件（请假单、报销单…）均可复用本钩子做统一控制：
 *   hidden  → 字段整体隐藏（v-if）
 *   edit    → 可编辑（仅流程非终态时）
 *   readonly/未配置 → 只读展示
 */
export type FieldPerm = "readonly" | "edit" | "hidden";

export function useFieldPerm(
  fieldPermissions: Ref<Record<string, FieldPerm>> | Record<string, FieldPerm>,
  isFlowFinal: Ref<boolean> | boolean
) {
  /** 读取某「表.列」key 的权限，未配置默认只读 */
  function getPermission(fieldKey: string): FieldPerm {
    const perm = (fieldPermissions as any)?.value ?? fieldPermissions;
    return perm?.[fieldKey] ?? "readonly";
  }

  /** 是否隐藏 */
  function isHidden(fieldKey: string): boolean {
    return getPermission(fieldKey) === "hidden";
  }

  /** 是否可编辑（流程终态下一律只读） */
  function isEditable(fieldKey: string): boolean {
    const final = (isFlowFinal as any)?.value ?? isFlowFinal;
    if (final) return false;
    return getPermission(fieldKey) === "edit";
  }

  return { getPermission, isHidden, isEditable };
}
