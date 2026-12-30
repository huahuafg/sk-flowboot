package com.sk.boot.flowengine.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 流程站内消息（审批待办通知）
 *
 * <p>流程"审批通过"跳转到下一节点时，由 {@code FlowMessageService.notifyTodoArrived}
 * 对下一节点全部处理人各写一条，供消息中心回看 + 未读数角标；同时通过 SSE
 * {@code flow-todo-arrived} 主题实时弹窗提醒在线用户。
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("flow_message")
public class FlowMessage extends BaseEntity {

    /** 流程编码 */
    private String flowCode;

    /** 流程名称 */
    private String flowName;

    /** 流程实例ID */
    private Long instanceId;

    /** 业务单据ID */
    private Long businessId;

    /** 当前待办节点名称 */
    private String nodeName;

    /** 消息标题 */
    private String title;

    /** 消息内容 */
    private String content;

    /** 接收人用户ID */
    private Long receiverId;

    /** 接收人显示名（部门-姓名） */
    private String receiverName;

    /** 是否已读(0未读 1已读) */
    private Integer isRead;

    /** 已读时间 */
    private LocalDateTime readTime;

    /** 触发人用户ID（上一节点处理人） */
    private String creatorId;

    /** 触发人显示名（部门-姓名） */
    private String creatorName;

    /** 删除标志(0未删 1删) */
    private Integer deleted;
}