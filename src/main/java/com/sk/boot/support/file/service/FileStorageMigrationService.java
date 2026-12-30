package com.sk.boot.support.file.service;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.support.file.mapper.SysFileObjectMapper;
import com.sk.boot.support.file.model.entity.SysFileObject;
import com.sk.boot.support.file.spi.StorageProvider;
import com.sk.boot.support.file.spi.StorageProviderRouter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 存量文件存储平滑迁移服务（后台专用线程池异步搬迁）
 *
 * <p>支持按时间范围与源存储类型平滑搬迁至目标存储驱动；
 * 采用字段级原子更新避免覆写并发 {@code ref_count}，并在更新成功后按旧桶名安全清理源对象。
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileStorageMigrationService {

    private final SysFileObjectMapper fileObjectMapper;
    private final StorageProviderRouter storageRouter;

    @Async("fileMigrationExecutor")
    public void migrateBatchAsync(String sourceStorageType, String targetStorageType, int batchSize) {
        migrateBatchAsync(sourceStorageType, targetStorageType, null, null, batchSize);
    }

    @Async("fileMigrationExecutor")
    public void migrateBatchAsync(String sourceStorageType, String targetStorageType,
                                  LocalDateTime startTime, LocalDateTime endTime, int batchSize) {
        int migrated = migrateBatch(sourceStorageType, targetStorageType, startTime, endTime, batchSize);
        log.info("[存储迁移] 异步迁移完成: {} -> {}, range=[{}, {}], 成功迁移对象数={}",
                sourceStorageType, targetStorageType, startTime, endTime, migrated);
    }

    public int migrateBatch(String sourceStorageType, String targetStorageType, int batchSize) {
        return migrateBatch(sourceStorageType, targetStorageType, null, null, batchSize);
    }

    public int migrateBatch(String sourceStorageType, String targetStorageType,
                            LocalDateTime startTime, LocalDateTime endTime, int batchSize) {
        if (StrUtil.isBlank(sourceStorageType) || StrUtil.isBlank(targetStorageType)) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "源存储类型与目标存储类型不能为空");
        }
        String srcType = sourceStorageType.trim().toLowerCase();
        String tgtType = targetStorageType.trim().toLowerCase();
        if (srcType.equals(tgtType)) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "源存储类型与目标存储类型相同，禁止同源迁移");
        }

        StorageProvider source = storageRouter.getProvider(srcType);
        StorageProvider target = storageRouter.getProvider(tgtType);

        LambdaQueryWrapper<SysFileObject> wrapper = new LambdaQueryWrapper<SysFileObject>()
                .eq(SysFileObject::getStorageType, srcType)
                .gt(SysFileObject::getRefCount, 0)
                .orderByAsc(SysFileObject::getId)
                .last("LIMIT " + Math.max(1, Math.min(batchSize, 500)));
        if (startTime != null) {
            wrapper.ge(SysFileObject::getCreateTime, startTime);
        }
        if (endTime != null) {
            wrapper.le(SysFileObject::getCreateTime, endTime);
        }

        List<SysFileObject> list = fileObjectMapper.selectList(wrapper);
        int success = 0;
        for (SysFileObject obj : list) {
            String oldBucket = obj.getBucket();
            String oldStorageType = obj.getStorageType();
            String objectKey = obj.getObjectKey();
            try (InputStream in = source.getObjectStream(oldBucket, objectKey, null, null)) {
                String newBucket = target.putObject(objectKey, in,
                        obj.getFileSize() != null ? obj.getFileSize() : -1L, obj.getMimeType());

                // 仅原子更新 storage_type 与 bucket，严禁 updateById 覆写并发变化的 ref_count
                int updated = fileObjectMapper.update(null, new LambdaUpdateWrapper<SysFileObject>()
                        .eq(SysFileObject::getId, obj.getId())
                        .eq(SysFileObject::getStorageType, oldStorageType)
                        .set(SysFileObject::getStorageType, target.getStorageType())
                        .set(SysFileObject::getBucket, newBucket));

                if (updated == 1) {
                    // 使用旧桶名安全删除源存储对象
                    source.deleteObject(oldBucket, objectKey);
                    success++;
                } else {
                    // 并发已被其他迁移任务更新，清理刚写入的目标副本避免孤儿文件
                    target.deleteObject(newBucket, objectKey);
                }
            } catch (Exception e) {
                log.warn("[存储迁移] 对象搬迁失败: objectId={}, key={}, err={}",
                        obj.getId(), objectKey, e.getMessage());
            }
        }
        return success;
    }
}
