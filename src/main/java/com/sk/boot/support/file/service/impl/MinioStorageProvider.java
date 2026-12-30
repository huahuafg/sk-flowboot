package com.sk.boot.support.file.service.impl;

import cn.hutool.core.util.StrUtil;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.support.file.spi.StorageProvider;
import io.minio.*;
import io.minio.http.Method;
import io.minio.messages.Item;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * MinIO 存储驱动实现
 *
 * <p>支持流式读写、Range 分段读取、预签名分片直传、32 路树形服务端 {@code composeObject}
 * 合并及小分片顺序流式兜底合并。
 *
 * @author sk
 */
@Data
@Slf4j
@Component
@ConfigurationProperties(prefix = "file-storage.minio")
@ConditionalOnProperty(prefix = "file-storage.minio", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MinioStorageProvider implements StorageProvider {

    /** MinIO/S3 composeObject 单次最大源数量 */
    private static final int MAX_COMPOSE_SOURCES = 32;
    /** S3/MinIO 服务端合并非末片最小字节数（5MB） */
    private static final long MIN_COMPOSE_PART_SIZE = 5L * 1024 * 1024;

    private String endpoint;
    private String accessKey;
    private String secretKey;
    private String bucket = "public";
    private String domain;

    private volatile MinioClient minioClient;

    @Override
    public String getStorageType() {
        return "minio";
    }

    @Override
    public boolean isAvailable() {
        return StrUtil.isNotBlank(endpoint)
                && StrUtil.isNotBlank(accessKey)
                && StrUtil.isNotBlank(secretKey)
                && StrUtil.isNotBlank(bucket);
    }

    @Override
    public String getDefaultBucket() {
        return bucket;
    }

    private MinioClient client() {
        if (minioClient == null) {
            synchronized (this) {
                if (minioClient == null) {
                    if (!isAvailable()) {
                        throw new BusinessException(ResultCode.SYSTEM_ERROR, "MinIO 未正确配置");
                    }
                    minioClient = MinioClient.builder()
                            .endpoint(endpoint)
                            .credentials(accessKey, secretKey)
                            .build();
                }
            }
        }
        return minioClient;
    }

    private void ensureBucket(String targetBucket) {
        try {
            String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
            if (!client().bucketExists(BucketExistsArgs.builder().bucket(b).build())) {
                client().makeBucket(MakeBucketArgs.builder().bucket(b).build());
            }
        } catch (Exception e) {
            log.warn("检查/创建 MinIO Bucket 失败: {}", e.getMessage());
        }
    }

    @Override
    public String putObject(String objectKey, InputStream inputStream, long size, String contentType) {
        ensureBucket(bucket);
        try {
            PutObjectArgs.Builder builder = PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .contentType(StrUtil.isNotBlank(contentType) ? contentType : "application/octet-stream");
            if (size >= 0) {
                builder.stream(inputStream, size, -1);
            } else {
                builder.stream(inputStream, -1, 10L * 1024 * 1024);
            }
            client().putObject(builder.build());
            return bucket;
        } catch (Exception e) {
            log.error("MinIO 写入失败: objectKey={}", objectKey, e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "MinIO 写入失败: " + e.getMessage());
        }
    }

    @Override
    public InputStream getObjectStream(String targetBucket, String objectKey, Long rangeStart, Long rangeEnd) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            GetObjectArgs.Builder builder = GetObjectArgs.builder()
                    .bucket(b)
                    .object(objectKey);
            if (rangeStart != null && rangeStart >= 0) {
                builder.offset(rangeStart);
                if (rangeEnd != null && rangeEnd >= rangeStart) {
                    builder.length(rangeEnd - rangeStart + 1);
                }
            }
            return client().getObject(builder.build());
        } catch (Exception e) {
            log.error("MinIO 读取失败: bucket={}, objectKey={}", b, objectKey, e);
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "MinIO 读取失败");
        }
    }

    @Override
    public boolean deleteObject(String targetBucket, String objectKey) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            client().removeObject(RemoveObjectArgs.builder().bucket(b).object(objectKey).build());
            return true;
        } catch (Exception e) {
            log.warn("MinIO 删除失败: bucket={}, objectKey={}, err={}", b, objectKey, e.getMessage());
            return false;
        }
    }

    @Override
    public boolean objectExists(String targetBucket, String objectKey) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            client().statObject(StatObjectArgs.builder().bucket(b).object(objectKey).build());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public long getObjectSize(String targetBucket, String objectKey) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            StatObjectResponse stat = client().statObject(
                    StatObjectArgs.builder().bucket(b).object(objectKey).build());
            return stat != null ? stat.size() : -1L;
        } catch (Exception e) {
            return -1L;
        }
    }

    @Override
    public void putChunk(String targetBucket, String tempKey, int chunkIndex, InputStream inputStream, long size) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        ensureBucket(b);
        String chunkObject = ".chunks/" + tempKey + "/" + chunkIndex;
        try {
            PutObjectArgs.Builder builder = PutObjectArgs.builder()
                    .bucket(b)
                    .object(chunkObject)
                    .contentType("application/octet-stream");
            if (size >= 0) {
                builder.stream(inputStream, size, -1);
            } else {
                builder.stream(inputStream, -1, 10L * 1024 * 1024);
            }
            client().putObject(builder.build());
        } catch (Exception e) {
            log.error("MinIO 写入分片失败: tempKey={}, chunkIndex={}", tempKey, chunkIndex, e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "MinIO 分片写入失败");
        }
    }

    @Override
    public List<Integer> listUploadedChunks(String targetBucket, String tempKey, int totalChunks) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        String prefix = ".chunks/" + tempKey + "/";
        Set<Integer> indices = new HashSet<>();
        try {
            Iterable<Result<Item>> results = client().listObjects(
                    ListObjectsArgs.builder().bucket(b).prefix(prefix).recursive(true).build());
            for (Result<Item> r : results) {
                String name = r.get().objectName();
                String suffix = name.substring(prefix.length());
                try {
                    int idx = Integer.parseInt(suffix);
                    if (idx >= 0 && idx < totalChunks) {
                        indices.add(idx);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Exception e) {
            log.warn("MinIO 列举分片失败: tempKey={}, err={}", tempKey, e.getMessage());
        }
        List<Integer> sorted = new ArrayList<>(indices);
        sorted.sort(Integer::compareTo);
        return sorted;
    }

    @Override
    public String mergeChunks(String targetBucket, String tempKey, int totalChunks, String targetObjectKey, String contentType) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        String mime = StrUtil.blankToDefault(contentType, "application/octet-stream");
        if (totalChunks <= 0) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "分片数量非法");
        }
        try {
            // 判定是否满足 S3/MinIO composeObject 条件（单片，或全部非末片 >= 5MB）
            boolean canServerCompose = totalChunks == 1 || allNonLastChunksAtLeast(b, tempKey, totalChunks, MIN_COMPOSE_PART_SIZE);
            if (canServerCompose) {
                composeHierarchical(b, tempKey, totalChunks, targetObjectKey, mime);
                return null;
            }
            // 非末片 < 5MB 时顺序流式归并至临时文件（每次仅打开 1 个 HTTP 流，计算 SHA-256 并单次上传）
            return mergeChunksViaTempFile(b, tempKey, totalChunks, targetObjectKey, mime);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("MinIO 合并分片失败: tempKey={}", tempKey, e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "MinIO 分片合并失败: " + e.getMessage());
        }
    }

    private boolean allNonLastChunksAtLeast(String b, String tempKey, int totalChunks, long minBytes) {
        for (int i = 0; i < totalChunks - 1; i++) {
            long sz = getObjectSize(b, ".chunks/" + tempKey + "/" + i);
            if (sz < minBytes) {
                return false;
            }
        }
        return true;
    }

    /**
     * 32 路树形分层 composeObject，突破单次 32 源分片上限并设置 Content-Type
     */
    private void composeHierarchical(String b, String tempKey, int totalChunks,
                                     String targetObjectKey, String mime) throws Exception {
        List<String> currentKeys = new ArrayList<>(totalChunks);
        for (int i = 0; i < totalChunks; i++) {
            currentKeys.add(".chunks/" + tempKey + "/" + i);
        }
        List<String> intermediates = new ArrayList<>();
        int round = 0;
        try {
            while (currentKeys.size() > MAX_COMPOSE_SOURCES) {
                round++;
                List<String> nextKeys = new ArrayList<>();
                for (int start = 0; start < currentKeys.size(); start += MAX_COMPOSE_SOURCES) {
                    int end = Math.min(start + MAX_COMPOSE_SOURCES, currentKeys.size());
                    List<String> batch = currentKeys.subList(start, end);
                    if (batch.size() == 1) {
                        nextKeys.add(batch.get(0));
                        continue;
                    }
                    String interKey = ".chunks/" + tempKey + "/_merge_r" + round + "_" + (start / MAX_COMPOSE_SOURCES);
                    List<ComposeSource> sources = batch.stream()
                            .map(k -> ComposeSource.builder().bucket(b).object(k).build())
                            .toList();
                    client().composeObject(ComposeObjectArgs.builder()
                            .bucket(b)
                            .object(interKey)
                            .sources(sources)
                            .build());
                    intermediates.add(interKey);
                    nextKeys.add(interKey);
                }
                currentKeys = nextKeys;
            }

            List<ComposeSource> finalSources = currentKeys.stream()
                    .map(k -> ComposeSource.builder().bucket(b).object(k).build())
                    .toList();
            client().composeObject(ComposeObjectArgs.builder()
                    .bucket(b)
                    .object(targetObjectKey)
                    .headers(Map.of("Content-Type", mime))
                    .sources(finalSources)
                    .build());
        } finally {
            for (String interKey : intermediates) {
                deleteObject(b, interKey);
            }
        }
    }

    private String mergeChunksViaTempFile(String b, String tempKey, int totalChunks,
                                          String targetObjectKey, String mime) throws Exception {
        Path tmp = Files.createTempFile("skboot-minio-merge-", ".bin");
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            long totalLen = 0;
            try (OutputStream out = Files.newOutputStream(tmp)) {
                for (int i = 0; i < totalChunks; i++) {
                    try (InputStream in = getObjectStream(b, ".chunks/" + tempKey + "/" + i, null, null)) {
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            out.write(buf, 0, n);
                            md.update(buf, 0, n);
                            totalLen += n;
                        }
                    }
                }
            }
            try (InputStream uploadIn = Files.newInputStream(tmp)) {
                client().putObject(PutObjectArgs.builder()
                        .bucket(b)
                        .object(targetObjectKey)
                        .contentType(mime)
                        .stream(uploadIn, totalLen, -1)
                        .build());
            }
            return HexFormat.of().formatHex(md.digest());
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    @Override
    public void deleteChunks(String targetBucket, String tempKey) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        String prefix = ".chunks/" + tempKey + "/";
        try {
            Iterable<Result<Item>> results = client().listObjects(
                    ListObjectsArgs.builder().bucket(b).prefix(prefix).recursive(true).build());
            for (Result<Item> r : results) {
                client().removeObject(RemoveObjectArgs.builder()
                        .bucket(b)
                        .object(r.get().objectName())
                        .build());
            }
        } catch (Exception e) {
            log.warn("MinIO 清理分片失败: tempKey={}, err={}", tempKey, e.getMessage());
        }
    }

    @Override
    public String getPresignedGetUrl(String targetBucket, String objectKey, int expireSeconds) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            return client().getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .bucket(b)
                    .object(objectKey)
                    .method(Method.GET)
                    .expiry(expireSeconds, TimeUnit.SECONDS)
                    .build());
        } catch (Exception e) {
            log.warn("生成 MinIO 预签名 GET URL 失败: {}", e.getMessage());
            return null;
        }
    }

    @Override
    public String getPresignedPutChunkUrl(String targetBucket, String tempKey, int chunkIndex, int expireSeconds) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        ensureBucket(b);
        String chunkObject = ".chunks/" + tempKey + "/" + chunkIndex;
        try {
            return client().getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .bucket(b)
                    .object(chunkObject)
                    .method(Method.PUT)
                    .expiry(expireSeconds, TimeUnit.SECONDS)
                    .build());
        } catch (Exception e) {
            log.warn("生成 MinIO 预签名 PUT URL 失败: {}", e.getMessage());
            return null;
        }
    }
}
