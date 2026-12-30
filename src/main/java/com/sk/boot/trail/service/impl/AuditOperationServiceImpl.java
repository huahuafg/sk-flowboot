package com.sk.boot.trail.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sk.boot.common.constant.RedisConstants;
import com.sk.boot.trail.mapper.AuditOperationMapper;
import com.sk.boot.trail.model.entity.AuditOperation;
import com.sk.boot.trail.service.AuditOperationService;
import com.sk.boot.trail.util.AuditHashUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 操作审计轨迹服务实现（SHA-256 哈希链存证）
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditOperationServiceImpl implements AuditOperationService {

    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final long LOCK_WAIT_SECONDS = 10L;

    private final AuditOperationMapper auditOperationMapper;
    private final ObjectProvider<RedissonClient> redissonClientProvider;
    private final ObjectProvider<PlatformTransactionManager> transactionManagerProvider;

    @Override
    public void record(String bizType, String bizId, String action, Object payload) {
        RedissonClient redissonClient = redissonClientProvider.getIfAvailable();
        RLock lock = null;
        boolean locked = false;
        if (redissonClient != null) {
            String lockKey = StrUtil.format(RedisConstants.Lock.AUDIT_CHAIN, bizType, bizId);
            lock = redissonClient.getLock(lockKey);
            try {
                // 使用 watchdog 自动续期，等待最多 10 秒，防止高并发审批同一单据导致哈希链分叉
                locked = lock.tryLock(LOCK_WAIT_SECONDS, TimeUnit.SECONDS);
                if (!locked) {
                    throw new IllegalStateException("获取审计哈希链分布式锁超时: " + lockKey);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("获取审计哈希链分布式锁被中断: " + lockKey, e);
            }
        }

        try {
            // 在锁内开启独立新事务（REQUIRES_NEW）：
            // 1) 读取最新已提交的链尾，规避 MySQL REPEATABLE READ 外层事务旧快照；
            // 2) 保证事务在释放分布式锁之前完成提交，杜绝并发分叉断链。
            PlatformTransactionManager txManager = transactionManagerProvider.getIfAvailable();
            if (txManager != null) {
                TransactionTemplate txTemplate = new TransactionTemplate(txManager);
                txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                txTemplate.executeWithoutResult(status -> doRecord(bizType, bizId, action, payload));
            } else {
                doRecord(bizType, bizId, action, payload);
            }
        } finally {
            if (locked && lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private void doRecord(String bizType, String bizId, String action, Object payload) {
        // 取上一条记录哈希（链尾）
        LambdaQueryWrapper<AuditOperation> qw = new LambdaQueryWrapper<AuditOperation>()
                .eq(AuditOperation::getBizType, bizType)
                .eq(AuditOperation::getBizId, bizId)
                .orderByDesc(AuditOperation::getId)
                .last("LIMIT 1");
        AuditOperation prev = auditOperationMapper.selectOne(qw);
        String prevHash = prev == null ? AuditHashUtil.emptyPrevHash() : prev.getCurHash();

        String operator = currentUser();
        // 复用同一个截断到秒的时间戳，保证哈希计算时间与入库时间严格一致（避免跨秒边界误报 BROKEN）
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        String operateTime = now.format(DTF);
        String detail = payload == null ? "" : JSONUtil.toJsonStr(payload);

        String curHash = AuditHashUtil.computeHash(prevHash, bizType, bizId, action, operator, operateTime, detail);

        AuditOperation op = new AuditOperation();
        op.setBizType(bizType);
        op.setBizId(bizId);
        op.setAction(action);
        op.setOperator(operator);
        op.setOperateTime(now);
        op.setDetail(detail);
        op.setPrevHash(prevHash);
        op.setCurHash(curHash);
        auditOperationMapper.insert(op);
    }

    @Override
    public Integer verifyChain(String bizType, String bizId) {
        LambdaQueryWrapper<AuditOperation> qw = new LambdaQueryWrapper<AuditOperation>()
                .eq(AuditOperation::getBizType, bizType)
                .eq(AuditOperation::getBizId, bizId)
                .orderByAsc(AuditOperation::getId);
        List<AuditOperation> list = auditOperationMapper.selectList(qw);

        String prevHash = AuditHashUtil.emptyPrevHash();
        for (int i = 0; i < list.size(); i++) {
            AuditOperation op = list.get(i);
            String expected = AuditHashUtil.computeHash(
                    prevHash, op.getBizType(), op.getBizId(), op.getAction(),
                    op.getOperator(),
                    op.getOperateTime() == null ? "" : op.getOperateTime().format(DTF),
                    op.getDetail());
            if (!expected.equalsIgnoreCase(op.getCurHash())) {
                return i; // 第 i 条被篡改
            }
            prevHash = op.getCurHash();
        }
        return null;
    }

    @Override
    public List<AuditOperation> listByBiz(String bizType, String bizId) {
        LambdaQueryWrapper<AuditOperation> qw = new LambdaQueryWrapper<AuditOperation>()
                .eq(AuditOperation::getBizType, bizType)
                .eq(AuditOperation::getBizId, bizId)
                .orderByAsc(AuditOperation::getId);
        return auditOperationMapper.selectList(qw);
    }

    private String currentUser() {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && StrUtil.isNotBlank(auth.getName())) {
                return auth.getName();
            }
        } catch (Exception ignored) {
        }
        return "system";
    }
}
