package com.sk.boot.support.message.model.entity;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 统一站内消息实体
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_message")
public class SysMessage extends BaseEntity {

    private String eventCode;
    private String bizType;
    private String bizId;
    private String title;
    private String content;
    private Long receiverId;
    private String receiverName;
    private Long senderId;
    private String senderName;
    private Integer isRead;
    private LocalDateTime readTime;
    private String extraJson;

    @TableLogic
    private Integer isDeleted;
}
