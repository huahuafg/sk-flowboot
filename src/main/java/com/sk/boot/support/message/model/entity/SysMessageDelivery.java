package com.sk.boot.support.message.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 消息多渠道投递记录实体
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_message_delivery")
public class SysMessageDelivery extends BaseEntity {

    private String eventId;
    private String eventCode;
    private String channel;
    private Long receiverId;
    private String title;
    private String content;
    private String payloadJson;
    private String status;
    private Integer retryCount;
    private LocalDateTime nextRetryTime;
    private String errorMessage;
}
