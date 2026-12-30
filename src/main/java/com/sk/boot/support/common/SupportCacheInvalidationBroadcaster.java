package com.sk.boot.support.common;

import cn.hutool.core.util.StrUtil;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 底座本地 Caffeine 缓存跨节点失效广播器（基于 Redis Pub/Sub）
 *
 * <p>单机或无 Redis 环境下自动降级为仅本机失效；集群环境下实时广播失效指令至全部节点。
 *
 * @author sk
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SupportCacheInvalidationBroadcaster {

    private static final String TOPIC_NAME = "skboot:support:cache:invalidate";

    private final ObjectProvider<RedissonClient> redissonProvider;
    private final Map<String, Consumer<String>> handlers = new ConcurrentHashMap<>();
    private volatile Integer listenerId;

    @PostConstruct
    public void init() {
        RedissonClient redisson = redissonProvider.getIfAvailable();
        if (redisson == null) {
            return;
        }
        try {
            RTopic topic = redisson.getTopic(TOPIC_NAME);
            listenerId = topic.addListener(String.class, (channel, payload) -> onMessage(payload));
        } catch (Exception e) {
            log.warn("[缓存广播] 注册 Redis Pub/Sub 监听失败（降级为单机模式）: {}", e.getMessage());
        }
    }

    @PreDestroy
    public void destroy() {
        RedissonClient redisson = redissonProvider.getIfAvailable();
        if (redisson != null && listenerId != null) {
            try {
                redisson.getTopic(TOPIC_NAME).removeListener(listenerId);
            } catch (Exception ignored) {
            }
        }
    }

    public void registerHandler(String namespace, Consumer<String> invalidator) {
        if (StrUtil.isNotBlank(namespace) && invalidator != null) {
            handlers.put(namespace.trim(), invalidator);
        }
    }

    public void publish(String namespace, String key) {
        if (StrUtil.hasBlank(namespace, key)) {
            return;
        }
        RedissonClient redisson = redissonProvider.getIfAvailable();
        if (redisson == null) {
            return;
        }
        try {
            redisson.getTopic(TOPIC_NAME).publish(namespace.trim() + ":" + key.trim());
        } catch (Exception e) {
            log.warn("[缓存广播] 发布缓存失效消息失败: namespace={}, key={}, err={}", namespace, key, e.getMessage());
        }
    }

    private void onMessage(String payload) {
        if (StrUtil.isBlank(payload)) {
            return;
        }
        int idx = payload.indexOf(':');
        if (idx <= 0 || idx >= payload.length() - 1) {
            return;
        }
        String namespace = payload.substring(0, idx);
        String key = payload.substring(idx + 1);
        Consumer<String> handler = handlers.get(namespace);
        if (handler != null) {
            try {
                handler.accept(key);
            } catch (Exception e) {
                log.warn("[缓存广播] 执行本地缓存失效回调失败: payload={}, err={}", payload, e.getMessage());
            }
        }
    }
}
