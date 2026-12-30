package com.sk.boot.support.file.spi;

import java.io.InputStream;
import java.util.List;

/**
 * 统一存储驱动 SPI
 *
 * <p>支持 {@code local}、{@code minio}、{@code aliyun}，并预留标准 {@code s3} 等扩展点。
 * 由 {@link StorageProviderRouter} 统一路由调度。
 *
 * @author sk
 */
public interface StorageProvider {

    /**
     * 存储驱动类型标识（如 local / minio / aliyun / s3）
     */
    String getStorageType();

    /**
     * 当前驱动是否已就绪可用
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * 获取当前驱动默认存储桶或本地根目录标识
     */
    default String getDefaultBucket() {
        return "";
    }

    /**
     * 流式写入完整对象
     *
     * @param objectKey   存储对象键（相对路径）
     * @param inputStream 数据流（调用方或实现方负责关闭）
     * @param size        对象字节长度（未知可传 -1）
     * @param contentType MIME 类型
     * @return 实际存储使用的 bucket
     */
    String putObject(String objectKey, InputStream inputStream, long size, String contentType);

    /**
     * 获取对象输入流（支持 Range 分段读取）
     *
     * @param bucket     存储桶（或本地根标识）
     * @param objectKey  对象键
     * @param rangeStart 起始字节（闭区间，null 表示从头开始）
     * @param rangeEnd   结束字节（闭区间，null 表示读到末尾）
     * @return 对象输入流（调用方负责关闭）
     */
    InputStream getObjectStream(String bucket, String objectKey, Long rangeStart, Long rangeEnd);

    /**
     * 删除物理对象
     */
    boolean deleteObject(String bucket, String objectKey);

    /**
     * 判断物理对象是否存在
     */
    boolean objectExists(String bucket, String objectKey);

    /**
     * 获取物理对象实际字节大小（未知或不存在时返回 -1）
     */
    default long getObjectSize(String bucket, String objectKey) {
        return -1L;
    }

    /**
     * 写入分片到临时区域
     */
    void putChunk(String bucket, String tempKey, int chunkIndex, InputStream inputStream, long size);

    /**
     * 列举已上传的分片索引（用于 Redis 缓存丢失时兜底恢复）
     */
    List<Integer> listUploadedChunks(String bucket, String tempKey, int totalChunks);

    /**
     * 流式合并分片为最终对象（严禁全量读入 byte[]）
     *
     * @return 合并后对象的 SHA-256（小写十六进制），若驱动内部流式计算并返回；否则返回 null 由上层校验
     */
    String mergeChunks(String bucket, String tempKey, int totalChunks, String targetObjectKey, String contentType);

    /**
     * 清理临时分片目录/对象
     */
    void deleteChunks(String bucket, String tempKey);

    /**
     * 获取短期预签名下载/预览 URL（不支持时返回 null）
     */
    default String getPresignedGetUrl(String bucket, String objectKey, int expireSeconds) {
        return null;
    }

    /**
     * 获取分片预签名 PUT 直传 URL（支持客户端并发直传对象存储，不支持时返回 null）
     */
    default String getPresignedPutChunkUrl(String bucket, String tempKey, int chunkIndex, int expireSeconds) {
        return null;
    }
}
