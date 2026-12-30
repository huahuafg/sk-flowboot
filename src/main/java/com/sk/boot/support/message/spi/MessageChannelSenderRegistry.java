package com.sk.boot.support.message.spi;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 消息渠道 SPI 注册中心
 *
 * @author sk
 */
@Component
public class MessageChannelSenderRegistry {

    private final ObjectProvider<MessageChannelSender> senderStream;
    private final List<MessageChannelSender> staticSenders;

    @Autowired
    public MessageChannelSenderRegistry(ObjectProvider<MessageChannelSender> senderStream) {
        this.senderStream = senderStream;
        this.staticSenders = null;
    }

    /** 供单元测试直接构造 */
    public MessageChannelSenderRegistry(List<MessageChannelSender> senders) {
        this.senderStream = null;
        this.staticSenders = senders == null ? Collections.emptyList() : List.copyOf(senders);
    }

    public Optional<MessageChannelSender> findByChannel(String channel) {
        if (!StringUtils.hasText(channel)) {
            return Optional.empty();
        }
        String target = channel.trim();
        List<MessageChannelSender> list = staticSenders != null
                ? staticSenders
                : (senderStream == null ? Collections.emptyList() : senderStream.orderedStream().toList());
        return list.stream()
                .filter(s -> target.equalsIgnoreCase(s.getChannel()))
                .findFirst();
    }
}
