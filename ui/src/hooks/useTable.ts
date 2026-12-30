import { ref } from "vue";

/**
 * 通用列表加载 hook
 *
 * 适用于不分页或服务端已分页的数据列表（业务后端直接返回数组 / { list, total }）。
 * 不处理勾选、弹窗、表单等 UI 状态，如需这些请改用 @/composables/usePageTable。
 */
export interface UseTableOptions<T = unknown> {
  /** 数据请求函数 */
  apiFn: (...args: any[]) => Promise<T[] | { list?: T[]; total?: number }>;
  /** 是否分页（true: 期望返回 {list,total}；false: 直接返回数组）。默认 false */
  isPaginated?: boolean;
  /** 是否立即拉取数据。默认 true */
  immediate?: boolean;
}

export function useTable<T = unknown>(options: UseTableOptions<T>) {
  const { apiFn, isPaginated = false, immediate = true } = options;

  const loading = ref(false);
  const list = ref<T[]>([]) as Ref<T[]>;
  const total = ref(0);

  async function fetchData(...args: any[]): Promise<void> {
    loading.value = true;
    try {
      const result = await apiFn(...args);
      if (isPaginated && result && typeof result === "object" && "list" in result) {
        list.value = (result.list as T[]) ?? [];
        total.value = Number(result.total ?? 0) || 0;
      } else if (Array.isArray(result)) {
        list.value = result;
        total.value = result.length;
      } else if (result && typeof result === "object" && "list" in (result as any)) {
        // 兜底：即使 isPaginated=false，也兼容 {list,total} 结构
        list.value = ((result as any).list as T[]) ?? [];
        total.value = Number((result as any).total ?? 0) || 0;
      } else {
        list.value = [];
        total.value = 0;
      }
    } catch {
      list.value = [];
      total.value = 0;
    } finally {
      loading.value = false;
    }
  }

  if (immediate) {
    fetchData();
  }

  return {
    loading,
    list,
    total,
    fetchData,
  };
}