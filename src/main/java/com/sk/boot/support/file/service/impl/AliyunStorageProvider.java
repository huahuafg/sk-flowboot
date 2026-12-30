package com.sk.boot.support.file.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aliyun.oss.HttpMethod;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.model.*;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.support.file.spi.StorageProvider;
import jakarta.annotation.PreDestroy;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/**
 * 阿里云 OSS 存储驱动实现
 *
 * <p>支持分页列举/清理（无 100 条截断）、标准 Multipart UploadPartCopy 服务端合并、
 * 预签名分片直传及优雅关闭连接池。
 *
 * @author sk
 */
@Data
@Slf4j
@Component
@ConfigurationProperties(prefix = "file-storage.aliyun")
@ConditionalOnProperty(prefix = "file-storage.aliyun", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AliyunStorageProvider implements StorageProvider {

    /** OSS Multipart Upload 非末片最小分片大小（100KB） */
    private static final long MIN_OSS_PART_SIZE = 100L * 1024;

    private String endpoint;
    private String accessKeyId;
    private String accessKeySecret;
    private String bucket = "default";

    private volatile OSS ossClient;

    @PreDestroy
    public void destroy() {
        OSS client = this.ossClient;
        if (client != null) {
            try {
                client.shutdown();
            } catch (Exception e) {
                log.warn("关闭 Aliyun OSS 客户端异常: {}", e.getMessage());
            }
        }
    }

    @Override
    public String getStorageType() {
        return "aliyun";
    }

    @Override
    public boolean isAvailable() {
        return StrUtil.isNotBlank(endpoint)
                && StrUtil.isNotBlank(accessKeyId)
                && !"your-access-key-id".equals(accessKeyId)
                && StrUtil.isNotBlank(accessKeySecret)
                && StrUtil.isNotBlank(bucket);
    }

    @Override
    public String getDefaultBucket() {
        return bucket;
    }

    private OSS client() {
        if (ossClient == null) {
            synchronized (this) {
                if (ossClient == null) {
                    if (!isAvailable()) {
                        throw new BusinessException(ResultCode.SYSTEM_ERROR, "阿里云 OSS 未正确配置");
                    }
                    ossClient = new OSSClientBuilder().build(endpoint, accessKeyId, accessKeySecret);
                }
            }
        }
        return ossClient;
    }

    @Override
    public String putObject(String objectKey, InputStream inputStream, long size, String contentType) {
        try {
            ObjectMetadata metadata = new ObjectMetadata();
            if (size >= 0) {
                metadata.setContentLength(size);
            }
            if (StrUtil.isNotBlank(contentType)) {
                metadata.setContentType(contentType);
            }
            client().putObject(new PutObjectRequest(bucket, objectKey, inputStream, metadata));
            return bucket;
        } catch (Exception e) {
            log.error("Aliyun OSS 写入失败: objectKey={}", objectKey, e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "OSS 写入失败");
        }
    }

    @Override
    public InputStream getObjectStream(String targetBucket, String objectKey, Long rangeStart, Long rangeEnd) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            GetObjectRequest req = new GetObjectRequest(b, objectKey);
            if (rangeStart != null && rangeStart >= 0) {
                long end = rangeEnd != null ? rangeEnd : -1;
                req.setRange(rangeStart, end);
            }
            OSSObject obj = client().getObject(req);
            return obj.getObjectContent();
        } catch (Exception e) {
            log.error("Aliyun OSS 读取失败: bucket={}, objectKey={}", b, objectKey, e);
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "OSS 读取失败");
        }
    }

    @Override
    public boolean deleteObject(String targetBucket, String objectKey) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            client().deleteObject(b, objectKey);
            return true;
        } catch (Exception e) {
            log.warn("Aliyun OSS 删除失败: bucket={}, objectKey={}", b, objectKey, e);
            return false;
        }
    }

    @Override
    public boolean objectExists(String targetBucket, String objectKey) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            return client().doesObjectExist(b, objectKey);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public long getObjectSize(String targetBucket, String objectKey) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            SimplifiedObjectMeta meta = client().getSimplifiedObjectMeta(b, objectKey);
            return meta != null ? meta.getSize() : -1L;
        } catch (Exception e) {
            return -1L;
        }
    }

    @Override
    public void putChunk(String targetBucket, String tempKey, int chunkIndex, InputStream inputStream, long size) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        String chunkKey = ".chunks/" + tempKey + "/" + chunkIndex;
        try {
            ObjectMetadata metadata = new ObjectMetadata();
            if (size >= 0) {
                metadata.setContentLength(size);
            }
            client().putObject(new PutObjectRequest(b, chunkKey, inputStream, metadata));
        } catch (Exception e) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "OSS 分片写入失败");
        }
    }

    @Override
    public List<Integer> listUploadedChunks(String targetBucket, String tempKey, int totalChunks) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        String prefix = ".chunks/" + tempKey + "/";
        Set<Integer> indices = new HashSet<>();
        try {
            String nextMarker = null;
            ObjectListing listing;
            do {
                ListObjectsRequest req = new ListObjectsRequest(b)
                        .withPrefix(prefix)
                        .withMarker(nextMarker)
                        .withMaxKeys(1000);
                listing = client().listObjects(req);
                for (OSSObjectSummary summary : listing.getObjectSummaries()) {
                    String suffix = summary.getKey().substring(prefix.length());
                    try {
                        int idx = Integer.parseInt(suffix);
                        if (idx >= 0 && idx < totalChunks) {
                            indices.add(idx);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
                nextMarker = listing.getNextMarker();
            } while (listing.isTruncated());
        } catch (Exception e) {
            log.warn("Aliyun OSS 列举分片失败: {}", e.getMessage());
        }
        List<Integer> list = new ArrayList<>(indices);
        list.sort(Integer::compareTo);
        return list;
    }

    @Override
    public String mergeChunks(String targetBucket, String tempKey, int totalChunks, String targetObjectKey, String contentType) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        String mime = StrUtil.blankToDefault(contentType, "application/octet-stream");
        if (totalChunks <= 0) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "分片数量非法");
        }
        try {
            // 优先使用 OSS 服务端 Multipart UploadPartCopy（零 JVM 网络回流，无连接池耗尽风险）
            boolean canServerMultipart = totalChunks == 1 || allNonLastChunksAtLeast(b, tempKey, totalChunks, MIN_OSS_PART_SIZE);
            if (canServerMultipart && totalChunks > 1) {
                mergeViaMultipartCopy(b, tempKey, totalChunks, targetObjectKey, mime);
                return null;
            }
            if (totalChunks == 1) {
                CopyObjectRequest copyReq = new CopyObjectRequest(b, ".chunks/" + tempKey + "/0", b, targetObjectKey);
                ObjectMetadata meta = new ObjectMetadata();
                meta.setContentType(mime);
                copyReq.setNewObjectMetadata(meta);
                client().copyObject(copyReq);
                return null;
            }
            // 非末片 < 100KB 时顺序逐片读取写入本地临时文件，单连接低内存合并
            return mergeViaTempFile(b, tempKey, totalChunks, targetObjectKey, mime);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Aliyun OSS 分片合并失败: tempKey={}", tempKey, e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "OSS 分片合并失败: " + e.getMessage());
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

    private void mergeViaMultipartCopy(String b, String tempKey, int totalChunks,
                                       String targetObjectKey, String mime) {
        ObjectMetadata meta = new ObjectMetadata();
        meta.setContentType(mime);
        InitiateMultipartUploadResult initRes = client().initiateMultipartUpload(
                new InitiateMultipartUploadRequest(b, targetObjectKey, meta));
        String uploadId = initRes.getUploadId();
        try {
            List<PartETag> partETags = new ArrayList<>(totalChunks);
            for (int i = 0; i < totalChunks; i++) {
                String chunkKey = ".chunks/" + tempKey + "/" + i;
                long chunkSize = getObjectSize(b, chunkKey);
                if (chunkSize <= 0) {
                    throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "OSS 分片不存在或为空: " + i);
                }
                UploadPartCopyRequest copyReq = new UploadPartCopyRequest(b, chunkKey, b, targetObjectKey);
                copyReq.setUploadId(uploadId);
                copyReq.setPartNumber(i + 1);
                copyReq.setBeginIndex(0L);
                copyReq.setPartSize(chunkSize);
                UploadPartCopyResult partRes = client().uploadPartCopy(copyReq);
                partETags.add(partRes.getPartETag());
            }
            client().completeMultipartUpload(new CompleteMultipartUploadRequest(b, targetObjectKey, uploadId, partETags));
        } catch (Exception e) {
            try {
                client().abortMultipartUpload(new AbortMultipartUploadRequest(b, targetObjectKey, uploadId));
            } catch (Exception ignored) {
            }
            throw e;
        }
    }

    private String mergeViaTempFile(String b, String tempKey, int totalChunks,
                                    String targetObjectKey, String mime) throws Exception {
        Path tmp = Files.createTempFile("skboot-oss-merge-", ".bin");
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
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentLength(totalLen);
            metadata.setContentType(mime);
            try (InputStream uploadIn = Files.newInputStream(tmp)) {
                client().putObject(new PutObjectRequest(b, targetObjectKey, uploadIn, metadata));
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
            String nextMarker = null;
            ObjectListing listing;
            do {
                ListObjectsRequest req = new ListObjectsRequest(b)
                        .withPrefix(prefix)
                        .withMarker(nextMarker)
                        .withMaxKeys(1000);
                listing = client().listObjects(req);
                List<String> keys = listing.getObjectSummaries().stream()
                        .map(OSSObjectSummary::getKey)
                        .toList();
                if (!keys.isEmpty()) {
                    client().deleteObjects(new DeleteObjectsRequest(b).withKeys(keys).withQuiet(true));
                }
                nextMarker = listing.getNextMarker();
            } while (listing.isTruncated());
        } catch (Exception e) {
            log.warn("Aliyun OSS 清理分片失败: {}", e.getMessage());
        }
    }

    @Override
    public String getPresignedGetUrl(String targetBucket, String objectKey, int expireSeconds) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        try {
            Date expiration = new Date(System.currentTimeMillis() + expireSeconds * 1000L);
            URL url = client().generatePresignedUrl(b, objectKey, expiration);
            return url != null ? url.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public String getPresignedPutChunkUrl(String targetBucket, String tempKey, int chunkIndex, int expireSeconds) {
        String b = StrUtil.isNotBlank(targetBucket) ? targetBucket : bucket;
        String chunkKey = ".chunks/" + tempKey + "/" + chunkIndex;
        try {
            GeneratePresignedUrlRequest req = new GeneratePresignedUrlRequest(b, chunkKey, HttpMethod.PUT);
            req.setExpiration(new Date(System.currentTimeMillis() + expireSeconds * 1000L));
            URL url = client().generatePresignedUrl(req);
            return url != null ? url.toString() : null;
        } catch (Exception e) {
            log.warn("生成 Aliyun OSS 预签名 PUT URL 失败: {}", e.getMessage());
            return null;
        }
    }
}
