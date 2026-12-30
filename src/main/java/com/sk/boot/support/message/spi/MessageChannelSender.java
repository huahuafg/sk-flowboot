package com.sk.boot.support.message.spi;

/**
 * 消息多渠道投递 SPI
 *
 * <p>底座内置 {@code IN_APP}、{@code SSE}、{@code EMAIL} 渠道；
 * 外部渠道（企业微信、钉钉、短信、小程序订阅）只需实现本接口并注册为 Spring Bean 即可自动接入。
 *
 * @author sk
 */
public interface MessageChannelSender {

    /**
     * 渠道标识（如 IN_APP / SSE / EMAIL / WECHAT / DINGTALK）
     */
    String getChannel();

    /**
     * 执行消息投递（失败时抛出异常以便消息中心记录状态并触发重试补偿）
     */
    void send(MessageDispatchContext context);
}
