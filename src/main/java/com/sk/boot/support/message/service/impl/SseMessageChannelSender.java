package com.sk.boot.support.message.service.impl;

import cn.hutool.core.util.StrUtil;
import com.sk.boot.support.message.spi.MessageChannelSender;
import com.sk.boot.support.message.spi.MessageDispatchContext;
import com.sk.boot.support.message.spi.MessageSkippedException;
import com.sk.boot.support.sse.SseService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SSE 实时推送渠道（复用 SseService；扩展变量隔离存放于 extra 字段避免覆写系统保留键）
 *
 * @author sk
 */
@Component
@RequiredArgsConstructor
public class SseMessageChannelSender implements MessageChannelSender {

    private final SseService sseService;

    @Override
    public String getChannel() {
        return "SSE";
    }

    @Override
    public void send(MessageDispatchContext ctx) {
        if (StrUtil.isBlank(ctx.getReceiverUsername())) {
            throw new MessageSkippedException("接收人缺少登录用户名，跳过 SSE 推送");
        }
        String topic = StrUtil.blankToDefault(ctx.getSseTopic(), "system-message");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventCode", ctx.getEventCode());
        payload.put("bizType", ctx.getBizType());
        payload.put("bizId", ctx.getBizId());
        payload.put("title", ctx.getTitle());
        payload.put("content", ctx.getContent());
        payload.put("timestamp", System.currentTimeMillis());
        if (ctx.getExtra() != null && !ctx.getExtra().isEmpty()) {
            payload.put("extra", ctx.getExtra());
        }
        sseService.sendToUser(ctx.getReceiverUsername(), topic, payload);
    }
}
