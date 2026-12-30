package com.sk.boot.support.sse.constant;

/**
 * SSE 业务主题常量
 *
 * @author Ray.Hao
 * @since 3.1.0
 */
public final class SseTopics {

    private SseTopics() {
    }

    /** 字典变更事件 */
    public static final String DICT = "dict";

    /** 系统消息事件 */
    public static final String SYSTEM = "system";

    /** 通知事件 */
    public static final String NOTICE = "notice";

    /** 通知撤回事件 */
    public static final String NOTICE_REVOKE = "notice-revoke";

    /* ==================== 流程相关事件（P3 改造） ==================== */

    /** 流程状态变更事件（终止/作废/撤销/审批结束等）：payload = FlowStatusEvent */
    public static final String FLOW_STATUS = "flow-status";

    /** 待办任务到达事件：payload = TodoArrivedEvent */
    public static final String FLOW_TODO_ARRIVED = "flow-todo-arrived";
}
