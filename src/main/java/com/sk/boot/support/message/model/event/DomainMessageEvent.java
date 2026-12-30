package com.sk.boot.support.message.model.event;

import lombok.Builder;
import lombok.Data;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 跨模块统一领域消息事件
 *
 * <p>内置事件编码：{@code TODO_ARRIVED}、{@code FLOW_COMPLETED}、
 * {@code FILE_VERSION_UPDATED}、{@code ASYNC_EXPORT_READY}。
 *
 * @author sk
 */
@Data
@Builder
public class DomainMessageEvent {

    public static final String EVENT_TODO_ARRIVED = "TODO_ARRIVED";
    public static final String EVENT_FLOW_COMPLETED = "FLOW_COMPLETED";
    public static final String EVENT_FILE_VERSION_UPDATED = "FILE_VERSION_UPDATED";
    public static final String EVENT_ASYNC_EXPORT_READY = "ASYNC_EXPORT_READY";

    /** 事件/模板编码 */
    private String eventCode;

    /** 业务类型 */
    private String bizType;

    /** 业务单据ID */
    private String bizId;

    /** 接收人用户ID列表 */
    private List<Long> receiverIds;

    /** 触发人用户ID */
    private Long senderId;

    /** 触发人显示名 */
    private String senderName;

    /** 兜底标题（当未配置模板时使用） */
    private String fallbackTitle;

    /** 兜底内容（当未配置模板时使用） */
    private String fallbackContent;

    /** 可选覆盖渠道（为空时取模板配置，模板无配置时默认 IN_APP,SSE） */
    private List<String> channels;

    /** 模板占位符变量 */
    @Builder.Default
    private Map<String, Object> variables = Collections.emptyMap();
}
