import { getFlowConfig } from "@/api/workflow";

/**
 * ============================================================
 *  流程编码 → 业务绑定 解析器（全系统级，一表多流程兼容）
 * ============================================================
 *
 *  注册表统一以「业务主表名」为 key（如 biz_leave_request），
 *  一表多流程场景以「主表名::bizType」为精确 key，
 *  一表一流程场景以「主表名」为缺省 key（大多数情况的冗余兜底）。
 *
 *  查找优先级：
 *  1. mainTable::bizType （绑定配置了 bizType 且注册表有精确条目）
 *  2. mainTable          （一表一流程缺省条目）
 *
 *  解析结果按 flowCode 缓存（Promise 级缓存，避免重复请求）。
 */

export interface FlowBizBinding {
  /** 流程编码 */
  flowCode: string;
  /** 业务主表名（如 biz_leave_request） */
  mainTable: string;
  /** 业务类型标识（一表多流程路由用，可为空） */
  bizType: string;
}

const bindingCache = new Map<string, Promise<FlowBizBinding | null>>();

/**
 * 解析流程编码对应的业务绑定（主表名 + 业务类型标识）
 * 未绑定主表或接口异常时返回 null
 */
export function resolveFlowBinding(flowCode: string): Promise<FlowBizBinding | null> {
  if (!flowCode) return Promise.resolve(null);
  let cached = bindingCache.get(flowCode);
  if (!cached) {
    cached = getFlowConfig(flowCode)
      .then((res: any) => {
        const mainTable = res?.mainTable || res?.main_table;
        if (!mainTable) return null;
        return {
          flowCode,
          mainTable,
          bizType: res?.bizType || res?.biz_type || "",
        } as FlowBizBinding;
      })
      .catch(() => null);
    bindingCache.set(flowCode, cached);
  }
  return cached;
}

/**
 * 在注册表中按绑定查找条目：
 * 优先「主表::bizType」精确匹配（一表多流程），回退「主表」（一表一流程）
 */
export function lookupByBinding<R>(registry: Record<string, R>, binding: FlowBizBinding | null): R | null {
  if (!binding?.mainTable) return null;
  const { mainTable, bizType } = binding;
  if (bizType && registry[`${mainTable}::${bizType}`]) {
    return registry[`${mainTable}::${bizType}`];
  }
  return registry[mainTable] || null;
}
