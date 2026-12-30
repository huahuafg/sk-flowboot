import { ref } from "vue";
import request from "@/utils/request";

/**
 * 节点字段权限渲染
 * 根据 流程编码(flowCode) + 节点编码(nodeCode) 拉取字段权限配置，
 * 返回每个字段的权限(readonly/edit/hidden)，供审批详情页按节点渲染。
 */
export function useFieldPermission() {
  const fieldPermissions = ref<Record<string, "readonly" | "edit" | "hidden">>({});
  const loading = ref(false);

  async function load(flowCode: string, nodeCode: string) {
    loading.value = true;
    try {
      const { data } = await request({
        url: "/api/v1/flow/field-permission",
        method: "get",
        params: { flowCode, nodeCode },
      });
      // 后端返回 Map<fieldKey, permission>，按对象解析
      const map: Record<string, "readonly" | "edit" | "hidden"> = {};
      if (data && typeof data === "object" && !Array.isArray(data)) {
        Object.entries(data as Record<string, string>).forEach(([k, v]) => {
          const val = String(v);
          if (val === "readonly" || val === "edit" || val === "hidden") {
            map[k] = val;
          } else {
            map[k] = "readonly";
          }
        });
      }
      fieldPermissions.value = map;
    } finally {
      loading.value = false;
    }
  }

  function getPermission(fieldKey: string): "readonly" | "edit" | "hidden" {
    return fieldPermissions.value[fieldKey] ?? "edit";
  }

  function isHidden(fieldKey: string): boolean {
    return getPermission(fieldKey) === "hidden";
  }

  function isReadonly(fieldKey: string): boolean {
    return getPermission(fieldKey) === "readonly";
  }

  return { fieldPermissions, loading, load, getPermission, isHidden, isReadonly };
}
