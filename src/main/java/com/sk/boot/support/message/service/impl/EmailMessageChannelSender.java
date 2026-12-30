package com.sk.boot.support.message.service.impl;

import cn.hutool.core.util.StrUtil;
import com.sk.boot.support.mail.EmailService;
import com.sk.boot.support.message.spi.MessageChannelSender;
import com.sk.boot.support.message.spi.MessageDispatchContext;
import com.sk.boot.support.message.spi.MessageSkippedException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 邮件通知渠道（复用 EmailService 严格模式发送；无邮箱或未配置时标记 SKIPPED，SMTP 异常进入 FAILED 重试）
 *
 * @author sk
 */
@Component
@RequiredArgsConstructor
public class EmailMessageChannelSender implements MessageChannelSender {

    private final ObjectProvider<EmailService> emailServiceProvider;

    @Override
    public String getChannel() {
        return "EMAIL";
    }

    @Override
    public void send(MessageDispatchContext ctx) {
        if (StrUtil.isBlank(ctx.getReceiverEmail())) {
            throw new MessageSkippedException("接收人未配置邮箱地址，跳过邮件发送");
        }
        EmailService emailService = emailServiceProvider.getIfAvailable();
        if (emailService == null) {
            throw new MessageSkippedException("邮件发送服务未启用，跳过邮件发送");
        }
        emailService.sendStrict(ctx.getReceiverEmail(), ctx.getTitle(), ctx.getContent());
    }
}
