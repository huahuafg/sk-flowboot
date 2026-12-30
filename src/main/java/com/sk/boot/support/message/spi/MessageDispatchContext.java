package com.sk.boot.support.message.spi;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 消息投递上下文（提供无参/全参构造函数以保证 Jackson 3 重试反序列化完整恢复）
 *
 * @author sk
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessageDispatchContext {

    private String eventId;
    private String eventCode;
    private String bizType;
    private String bizId;
    private Long receiverId;
    private String receiverUsername;
    private String receiverDisplayName;
    private String receiverEmail;
    private Long senderId;
    private String senderName;
    private String title;
    private String content;
    private String sseTopic;
    private Map<String, Object> extra;
}
