package com.sk.boot.config.property;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 文件存储顶层配置：存储类型与上传限制。
 * <p>
 * minio / aliyun / local 子树由各自 {@code FileService} / {@code StorageProvider} 实现类绑定，
 * 此处仅承载 {@code type} 与 {@code upload}。
 */
@Data
@Component
@ConfigurationProperties(prefix = "file-storage")
public class FileStorageProperties {

    /** 存储类型：minio | aliyun | local（默认 local） */
    private String type = "local";

    private Upload upload = new Upload();

    @Data
    public static class Upload {

        /** 单文件大小上限，如 50MB；同时作为 spring.servlet.multipart 的上限 */
        private String maxFileSize;

        /** 允许的文件扩展名白名单（置空表示不限制） */
        private List<String> allowedExtensions;

        /** 按业务类型配置允许的扩展名白名单（key=bizType，优先于全局白名单；高危黑名单始终生效） */
        private Map<String, List<String>> bizAllowedExtensions = new LinkedHashMap<>();

        /** 默认分片大小（字节），默认 5MB */
        private long chunkSize = 5L * 1024 * 1024;

        /** 分片上传会话过期时间（小时），默认 24 小时 */
        private int chunkExpireHours = 24;

        /** 单次请求最大分片数限制，防止恶意大文件拆分 */
        private int maxChunks = 2000;

        /** 单用户最大并发分片上传数（防止占满连接池与磁盘） */
        private int maxConcurrentChunksPerUser = 10;

        /** 单次批量打包 ZIP 最大文件数上限 */
        private int maxBatchDownloadFiles = 100;

        /** 孤儿物理对象清理保护期（天），默认 7 天 */
        private int orphanGraceDays = 7;

        /** 是否启用文件魔数（Magic Number）校验，默认开启 */
        private boolean magicCheckEnabled = true;

        /** 对象存储（minio/aliyun）是否启用客户端预签名分片直传，默认关闭以兼容内网代理环境 */
        private boolean presignedUploadEnabled = false;

        /** 预签名预览/直传 URL 有效期（秒），默认 300 秒 */
        private int presignedUrlExpireSeconds = 300;
    }

    /**
     * 允许扩展名集合（小写、不含点）；空集合表示不限制。
     */
    public Set<String> getAllowedExtensions() {
        if (upload == null || upload.allowedExtensions == null) {
            return Collections.emptySet();
        }
        return normalizeExtensions(upload.allowedExtensions);
    }

    /**
     * 按业务场景获取允许的扩展名集合（未配置时返回空集合）
     */
    public Set<String> getBizAllowedExtensions(String bizType) {
        if (upload == null || upload.bizAllowedExtensions == null || bizType == null || bizType.isBlank()) {
            return Collections.emptySet();
        }
        String key = bizType.trim();
        List<String> list = upload.bizAllowedExtensions.get(key);
        if (list == null) {
            list = upload.bizAllowedExtensions.get(key.toLowerCase(Locale.ROOT));
        }
        return normalizeExtensions(list);
    }

    private static Set<String> normalizeExtensions(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptySet();
        }
        return raw.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .map(s -> s.startsWith(".") ? s.substring(1) : s)
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }
}
