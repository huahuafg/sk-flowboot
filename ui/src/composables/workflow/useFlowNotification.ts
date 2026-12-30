import { onBeforeUnmount, onMounted } from "vue";
import { ElNotification } from "element-plus";
import { useRouter } from "vue-router";
import { useSse, SseTopics, type FlowStatusEvent, type TodoArrivedEvent } from "@/composables/sse";

/**
 * ============================================================
 *  流程状态变更通知订阅（P3 改造）
 * ============================================================
 *
 *  <p>封装流程 SSE 事件的订阅与 UI 通知展示。
 *  在任意页面 setup 中调用即可自动订阅：
 *  <pre>
 *    // 全局订阅（如 App.vue 或 Layout.vue 中），全页面生效
 *    useFlowNotification();
 *  </pre>
 *
 *  <p>功能：
 *  <ul>
 *    <li>审批通过/驳回/终止/撤销 → 右上角弹通知</li>
 *    <li>点击通知可直接跳转至流程详情页</li>
 *    <li>回调接口允许业务自定义事件处理（见 onEvent 参数）</li>
 *  </ul>
 *
 * @author sk
 */
export interface UseFlowNotificationOptions {
  /** 是否自动弹 ElNotification（默认 true） */
  notify?: boolean;
  /** 自定义事件处理回调（可选），返回 false 可阻止默认通知 */
  onEvent?: (ev: FlowStatusEvent) => void | false;
  /** 点击通知时的跳转路由（默认跳流程详情） */
  getDetailPath?: (ev: FlowStatusEvent) => string;
}

const ACTION_TYPE_ICON: Record<string, string> = {
  APPROVED:   "success",
  REJECTED:   "error",
  TERMINATED: "warning",
  REVOKED:    "info",
};

const ACTION_TYPE_TITLE: Record<string, string> = {
  APPROVED:   "✓ 审批通过",
  REJECTED:   "✕ 审批驳回",
  TERMINATED: "■ 流程终止",
  REVOKED:    "↺ 流程撤销",
};

export function useFlowNotification(options: UseFlowNotificationOptions = {}) {
  const router = useRouter();
  const sse = useSse();
  let cleanupFn: (() => void) | null = null;
  let todoCleanupFn: (() => void) | null = null;

  /** 跳转详情页（默认） */
  const defaultDetailPath = (ev: FlowStatusEvent) => {
    return `/workflow/detail/${ev.instanceId}`;
  };

  /** 处理单个流程状态事件 */
  const handleEvent = (ev: FlowStatusEvent) => {
    if (!ev) return;

    // 业务自定义回调：返回 false 阻止默认通知
    if (typeof options.onEvent === "function") {
      const result = options.onEvent(ev);
      if (result === false) return;
    }
    if (options.notify === false) return;

    const type = (ACTION_TYPE_ICON[ev.actionType] || "info") as any;
    const title = ACTION_TYPE_TITLE[ev.actionType] || "流程通知";
    const bizLabel = ev.businessLabel || `${ev.flowName || ev.flowCode} #${ev.businessId}`;

    ElNotification({
      title,
      message: buildMessage(ev, bizLabel),
      type,
      duration: ev.actionType === "APPROVED" ? 4500 : 6000,
      showClose: true,
      dangerouslyUseHTMLString: false,
      onClick: () => {
        const path = options.getDetailPath
          ? options.getDetailPath(ev)
          : defaultDetailPath(ev);
        router.push(path);
      },
    });
  };

  /** 组装通知正文 */
  function buildMessage(ev: FlowStatusEvent, bizLabel: string): string {
    const lines: string[] = [];
    lines.push(`业务单据：${bizLabel}`);
    lines.push(`处理人：${ev.operatorName || "系统"}`);
    if (ev.message && ev.message.trim()) {
      const msg = ev.message.length > 40
        ? ev.message.slice(0, 40) + "…"
        : ev.message;
      lines.push(`意见：${msg}`);
    }
    const d = new Date(ev.timestamp || Date.now());
    const pad = (n: number) => (n < 10 ? "0" + n : String(n));
    lines.push(
      `时间：${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
    );
    return lines.join("\n");
  }

  /** 处理"新待办到达"事件（审批通过后推送给下一节点处理人） */
  const handleTodoArrived = (ev: TodoArrivedEvent) => {
    if (!ev) return;
    ElNotification({
      title: ev.title || "新待办",
      message: ev.content || `${ev.nodeName || ev.flowName}有新的审批待办`,
      type: "info",
      duration: 6000,
      showClose: true,
      dangerouslyUseHTMLString: false,
      onClick: () => {
        const path = `/workflow/detail/${ev.instanceId}`;
        router.push(path);
      },
    });
  };

  onMounted(() => {
    cleanupFn = sse.on<FlowStatusEvent>(SseTopics.FLOW_STATUS, handleEvent);
    onBeforeUnmount(() => {
      cleanupFn?.();
      cleanupFn = null;
    });
    // 订阅"新待办到达"事件
    todoCleanupFn = sse.on<TodoArrivedEvent>(SseTopics.FLOW_TODO_ARRIVED, handleTodoArrived);
    onBeforeUnmount(() => {
      todoCleanupFn?.();
      todoCleanupFn = null;
    });
  });
}
