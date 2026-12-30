package com.sk.boot.support.message.service.impl;

import com.sk.boot.support.message.mapper.SysMessageMapper;
import com.sk.boot.support.message.model.entity.SysMessage;
import com.sk.boot.support.message.spi.MessageChannelSender;
import com.sk.boot.support.message.spi.MessageDispatchContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 站内信渠道（落库 sys_message）
 *
 * @author sk
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InAppMessageChannelSender implements MessageChannelSender {

    private final SysMessageMapper messageMapper;
    private final JsonMapper jsonMapper;

    @Override
    public String getChannel() {
        return "IN_APP";
    }

    @Override
    public void send(MessageDispatchContext ctx) {
        SysMessage msg = new SysMessage();
        msg.setEventCode(ctx.getEventCode());
        msg.setBizType(ctx.getBizType());
        msg.setBizId(ctx.getBizId());
        msg.setTitle(ctx.getTitle());
        msg.setContent(ctx.getContent());
        msg.setReceiverId(ctx.getReceiverId());
        msg.setReceiverName(ctx.getReceiverDisplayName());
        msg.setSenderId(ctx.getSenderId());
        msg.setSenderName(ctx.getSenderName());
        msg.setIsRead(0);
        if (ctx.getExtra() != null && !ctx.getExtra().isEmpty()) {
            try {
                msg.setExtraJson(jsonMapper.writeValueAsString(ctx.getExtra()));
            } catch (Exception ignored) {
            }
        }
        messageMapper.insert(msg);
    }
}
