package com.sk.boot.flowengine.model.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 流程状态变更 SSE 事件（P3 改造：终止/作废/撤销/审批结束 → 通知发起人）
 *
 * <p>事件通过 {@code SseTopics.FLOW_STATUS} 主题推送给发起人，
 * 前端可订阅后弹出提示、刷新待办列表或发送站内信/邮件。
 *
 * @author sk
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FlowStatusEvent implements Serializable {

    /** 流程编码，如 "leave" */
    private String flowCode;
    /** 流程名称，如 "请假流程" */
    private String flowName;
    /** 流程实例 ID（字符串，避免 JS 精度丢失） */
    private String instanceId;
    /** 业务单据 ID（字符串） */
    private String businessId;
    /** 业务单据标签，如 "请假单 #12" */
    private String businessLabel;

    /**
     * 变更动作类型（枚举字符串，便于前端直接展示）：
     * <pre>
     *   APPROVED    审批通过
     *   REJECTED    审批驳回
     *   TERMINATED  流程终止
     *   REVOKED     流程撤销/作废
     * </pre>
     */
    private String actionType;
    /** 中文动作描述，用于提示文案 */
    private String actionText;

    /** 处理人（谁执行的这个动作）*/
    private String operatorName;
    /** 处理意见（message）*/
    private String message;

    /** 事件发生时间戳（ms）*/
    private Long timestamp;
}
