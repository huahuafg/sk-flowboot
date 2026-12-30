package com.sk.boot.flowengine.model.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 待办任务到达 SSE 事件（P3 改造：审批通过后通知下一节点全部处理人）
 *
 * <p>事件通过 {@code SseTopics.FLOW_TODO_ARRIVED} 主题推送给下一节点各处理人，
 * 前端订阅后弹出"有新的审批待办"提示并跳转到对应详情页。消息同时落 {@code flow_message}
 * 表供消息中心回看。
 *
 * @author sk
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TodoArrivedEvent implements Serializable {

    /** 站内消息ID（字符串，避免 JS 精度丢失） */
    private String messageId;
    /** 流程编码 */
    private String flowCode;
    /** 流程名称 */
    private String flowName;
    /** 流程实例 ID（字符串） */
    private String instanceId;
    /** 待办节点名称 */
    private String nodeName;
    /** 消息标题 */
    private String title;
    /** 消息内容 */
    private String content;
    /** 事件发生时间戳（ms） */
    private Long timestamp;
}