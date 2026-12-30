package com.sk.boot.support.message.spi;

/**
 * 消息渠道主动跳过异常（如接收人未配置邮箱或渠道服务未启用），
 * 用于让消息中心将投递记录标记为 {@code SKIPPED} 而非误标为 {@code SUCCESS}。
 *
 * @author sk
 */
public class MessageSkippedException extends RuntimeException {

    public MessageSkippedException(String message) {
        super(message);
    }
}
