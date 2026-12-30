package com.sk.boot.support.file.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.sk.boot.config.property.FileStorageProperties;
import com.sk.boot.support.file.mapper.SysFileChunkSessionMapper;
import com.sk.boot.support.file.mapper.SysFileObjectMapper;
import com.sk.boot.support.file.model.entity.SysFileChunkSession;
import com.sk.boot.support.file.model.entity.SysFileObject;
import com.sk.boot.support.file.spi.StorageProvider;
import com.sk.boot.support.file.spi.StorageProviderRouter;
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
 * 文件中心定时清理任务（多实例分布式锁 + CAS 竞态防护）
 *
 * <p>1. 清理过期未完成的分片上传临时文件并原子标记会话 EXPIRED、释放 Redis BitSet。<br>
 * 2. 加内容寻址锁后先执行条件删除 {@code ref_count <= 0 AND update_time < threshold}，
 * 确认受影响行数 == 1 后再删除物理对象，杜绝并发秒传误删活文件。
 *
 * @author sk
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileCleanupTask {

    private static final String CLEANUP_TASK_LOCK = "file:cleanup:task";
    private static final String MERGE_LOCK_PREFIX = "file:merge:";
    private static final String CAS_LOCK_PREFIX = "file:cas:";
    private static final String CHUNK_BITMAP_PREFIX = "file:chunk:bitmap:";

    private final SysFileChunkSessionMapper chunkSessionMapper;
    private final SysFileObjectMapper fileObjectMapper;
    private final StorageProviderRouter storageRouter;
    private final FileStorageProperties fileStorageProperties;
    private final ObjectProvider<RedissonClient> redissonProvider;

    @Scheduled(cron = "0 30 3 * * ?")
    public void cleanupExpiredChunksAndOrphans() {
        RedissonClient redisson = redissonProvider.getIfAvailable();
        RLock taskLock = redisson != null ? redisson.getLock(CLEANUP_TASK_LOCK) : null;
        boolean locked = false;
        try {
            if (taskLock != null) {
                locked = taskLock.tryLock(0, 30, TimeUnit.MINUTES);
                if (!locked) {
                    log.debug("[文件清理] 其他实例正在执行清理任务，跳过本轮");
                    return;
                }
            }
            int chunks = cleanExpiredChunkSessions();
            int orphans = cleanOrphanObjects();
            if (chunks > 0 || orphans > 0) {
                log.info("[文件清理] 本轮清理完成: expiredSessions={}, orphanObjects={}", chunks, orphans);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (taskLock != null && locked && taskLock.isHeldByCurrentThread()) {
                taskLock.unlock();
            }
        }
    }

    public int cleanExpiredChunkSessions() {
        LocalDateTime now = LocalDateTime.now();
        List<SysFileChunkSession> expired = chunkSessionMapper.selectList(
                new LambdaQueryWrapper<SysFileChunkSession>()
                        .in(SysFileChunkSession::getStatus, List.of("INIT", "UPLOADING"))
                        .lt(SysFileChunkSession::getExpireTime, now)
                        .last("LIMIT 200"));
        RedissonClient redisson = redissonProvider.getIfAvailable();
        int cleaned = 0;
        for (SysFileChunkSession session : expired) {
            RLock mergeLock = redisson != null ? redisson.getLock(MERGE_LOCK_PREFIX + session.getUploadId()) : null;
            boolean locked = false;
            try {
                if (mergeLock != null) {
                    locked = mergeLock.tryLock(0, 60, TimeUnit.SECONDS);
                    if (!locked) {
                        continue; // 正在合并中，跳过
                    }
                }
                int updated = chunkSessionMapper.update(null, new LambdaUpdateWrapper<SysFileChunkSession>()
                        .eq(SysFileChunkSession::getId, session.getId())
                        .in(SysFileChunkSession::getStatus, List.of("INIT", "UPLOADING"))
                        .lt(SysFileChunkSession::getExpireTime, LocalDateTime.now())
                        .set(SysFileChunkSession::getStatus, "EXPIRED"));
                if (updated == 1) {
                    StorageProvider provider = storageRouter.getProvider(session.getStorageType());
                    provider.deleteChunks(session.getBucket(), session.getTempKey());
                    if (redisson != null) {
                        try {
                            redisson.getBitSet(CHUNK_BITMAP_PREFIX + session.getUploadId()).delete();
                        } catch (Exception ignored) {
                        }
                    }
                    cleaned++;
                }
            } catch (Exception e) {
                log.warn("[文件清理] 清理过期分片失败: uploadId={}, err={}", session.getUploadId(), e.getMessage());
            } finally {
                if (mergeLock != null && locked && mergeLock.isHeldByCurrentThread()) {
                    mergeLock.unlock();
                }
            }
        }
        return cleaned;
    }

    public int cleanOrphanObjects() {
        int graceDays = fileStorageProperties.getUpload() != null
                ? fileStorageProperties.getUpload().getOrphanGraceDays() : 7;
        LocalDateTime threshold = LocalDateTime.now().minusDays(graceDays);
        List<SysFileObject> orphans = fileObjectMapper.selectList(
                new LambdaQueryWrapper<SysFileObject>()
                        .le(SysFileObject::getRefCount, 0)
                        .lt(SysFileObject::getUpdateTime, threshold)
                        .last("LIMIT 200"));
        RedissonClient redisson = redissonProvider.getIfAvailable();
        int cleaned = 0;
        for (SysFileObject obj : orphans) {
            RLock casLock = redisson != null
                    ? redisson.getLock(CAS_LOCK_PREFIX + obj.getSha256() + ":" + obj.getFileSize()) : null;
            boolean locked = false;
            try {
                if (casLock != null) {
                    locked = casLock.tryLock(2, 30, TimeUnit.SECONDS);
                    if (!locked) {
                        continue;
                    }
                }
                // 先执行原子条件删除，杜绝并发秒传 ref_count 升为 1 后误删活文件
                int deleted = fileObjectMapper.delete(new LambdaQueryWrapper<SysFileObject>()
                        .eq(SysFileObject::getId, obj.getId())
                        .le(SysFileObject::getRefCount, 0)
                        .lt(SysFileObject::getUpdateTime, threshold));
                if (deleted == 1) {
                    StorageProvider provider = storageRouter.getProvider(obj.getStorageType());
                    provider.deleteObject(obj.getBucket(), obj.getObjectKey());
                    cleaned++;
                }
            } catch (Exception e) {
                log.warn("[文件清理] 清理孤儿物理对象失败: objectId={}, err={}", obj.getId(), e.getMessage());
            } finally {
                if (casLock != null && locked && casLock.isHeldByCurrentThread()) {
                    casLock.unlock();
                }
            }
        }
        return cleaned;
    }
}
