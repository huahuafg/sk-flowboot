package com.sk.boot.support.message.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sk.boot.support.message.mapper.SysMessageDeliveryMapper;
import com.sk.boot.support.message.model.entity.SysMessageDelivery;
import com.sk.boot.support.message.service.MessageCenterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 失败消息定时补偿重试任务（带 Redisson 分布式锁防多实例重复重发）
 *
 * @author sk
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MessageRetryTask {

    private static final String RETRY_TASK_LOCK = "message:retry:task";

    private final SysMessageDeliveryMapper deliveryMapper;
    private final MessageCenterService messageCenterService;
    private final ObjectProvider<RedissonClient> redissonProvider;

    @Scheduled(cron = "0 */2 * * * ?")
    public void retryFailedDeliveries() {
        RedissonClient redisson = redissonProvider.getIfAvailable();
        RLock lock = redisson != null ? redisson.getLock(RETRY_TASK_LOCK) : null;
        boolean locked = false;
        try {
            if (lock != null) {
                locked = lock.tryLock(0, 90, TimeUnit.SECONDS);
                if (!locked) {
                    return;
                }
            }
            List<SysMessageDelivery> failed = deliveryMapper.selectList(
                    new LambdaQueryWrapper<SysMessageDelivery>()
                            .eq(SysMessageDelivery::getStatus, "FAILED")
                            .le(SysMessageDelivery::getNextRetryTime, LocalDateTime.now())
                            .last("LIMIT 50"));
            for (SysMessageDelivery item : failed) {
                messageCenterService.retryDelivery(item.getId());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (lock != null && locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
