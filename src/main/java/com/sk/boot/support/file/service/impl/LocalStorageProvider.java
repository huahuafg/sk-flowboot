package com.sk.boot.support.file.service.impl;

import cn.hutool.core.util.StrUtil;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.support.file.spi.StorageProvider;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * 纯净本地存储驱动实现（不依赖任何外部中间件）
 *
 * <p>支撑流式写入、Range 分段读取、分片断点续传、流式合并及严格路径边界与符号链接防逃逸校验。
 *
 * @author sk
 */
@Data
@Slf4j
@Component
@ConfigurationProperties(prefix = "file-storage.local")
@ConditionalOnProperty(prefix = "file-storage.local", name = "enabled", havingValue = "true", matchIfMissing = true)
public class LocalStorageProvider implements StorageProvider {

    /** 本地存储根目录 */
    private String path = "./uploads/";

    @Override
    public String getStorageType() {
        return "local";
    }

    @Override
    public boolean isAvailable() {
        return StrUtil.isNotBlank(path);
    }

    @Override
    public String getDefaultBucket() {
        return "local";
    }

    @Override
    public String putObject(String objectKey, InputStream inputStream, long size, String contentType) {
        Path target = resolveSafePath(objectKey);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
            return getDefaultBucket();
        } catch (IOException e) {
            log.error("本地存储写入失败: objectKey={}", objectKey, e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "本地文件写入失败");
        }
    }

    @Override
    public InputStream getObjectStream(String bucket, String objectKey, Long rangeStart, Long rangeEnd) {
        Path target = resolveSafePath(objectKey);
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                || Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(target)) {
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "文件不存在或路径非法");
        }
        try {
            InputStream in = Files.newInputStream(target, StandardOpenOption.READ);
            if (rangeStart != null && rangeStart > 0) {
                long skipped = 0;
                while (skipped < rangeStart) {
                    long s = in.skip(rangeStart - skipped);
                    if (s <= 0) {
                        if (in.read() == -1) {
                            break;
                        }
                        skipped++;
                    } else {
                        skipped += s;
                    }
                }
            }
            if (rangeEnd != null) {
                long start = rangeStart != null ? rangeStart : 0L;
                long maxBytes = Math.max(0L, rangeEnd - start + 1L);
                return new BoundedInputStream(in, maxBytes);
            }
            return in;
        } catch (IOException e) {
            log.error("本地存储读取失败: objectKey={}", objectKey, e);
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "本地文件读取失败");
        }
    }

    @Override
    public boolean deleteObject(String bucket, String objectKey) {
        try {
            Path target = resolveSafePath(objectKey);
            if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                    || Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)
                    || Files.isSymbolicLink(target)) {
                return false;
            }
            return Files.deleteIfExists(target);
        } catch (Exception e) {
            log.warn("删除本地对象失败: objectKey={}, err={}", objectKey, e.getMessage());
            return false;
        }
    }

    @Override
    public boolean objectExists(String bucket, String objectKey) {
        try {
            Path target = resolveSafePath(objectKey);
            return Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                    && Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public long getObjectSize(String bucket, String objectKey) {
        try {
            Path target = resolveSafePath(objectKey);
            if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                    || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                return -1L;
            }
            return Files.size(target);
        } catch (Exception e) {
            return -1L;
        }
    }

    @Override
    public void putChunk(String bucket, String tempKey, int chunkIndex, InputStream inputStream, long size) {
        Path chunkPath = resolveSafePath(".chunks/" + tempKey + "/" + chunkIndex);
        try {
            Files.createDirectories(chunkPath.getParent());
            Files.copy(inputStream, chunkPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("写入本地分片失败: tempKey={}, chunkIndex={}", tempKey, chunkIndex, e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "分片写入失败");
        }
    }

    @Override
    public List<Integer> listUploadedChunks(String bucket, String tempKey, int totalChunks) {
        List<Integer> uploaded = new ArrayList<>();
        try {
            Path dir = resolveSafePath(".chunks/" + tempKey);
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                return uploaded;
            }
            for (int i = 0; i < totalChunks; i++) {
                if (Files.isRegularFile(dir.resolve(String.valueOf(i)), LinkOption.NOFOLLOW_LINKS)) {
                    uploaded.add(i);
                }
            }
        } catch (Exception e) {
            log.warn("扫描本地分片失败: tempKey={}, err={}", tempKey, e.getMessage());
        }
        return uploaded;
    }

    @Override
    public String mergeChunks(String bucket, String tempKey, int totalChunks, String targetObjectKey, String contentType) {
        Path target = resolveSafePath(targetObjectKey);
        Path tempTarget = resolveSafePath(targetObjectKey + ".merging");
        try {
            Files.createDirectories(target.getParent());
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            try (OutputStream out = Files.newOutputStream(tempTarget,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
                for (int i = 0; i < totalChunks; i++) {
                    Path chunkPath = resolveSafePath(".chunks/" + tempKey + "/" + i);
                    if (!Files.exists(chunkPath, LinkOption.NOFOLLOW_LINKS)
                            || Files.isSymbolicLink(chunkPath)) {
                        throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "缺失分片: " + i);
                    }
                    try (InputStream in = Files.newInputStream(chunkPath, StandardOpenOption.READ)) {
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            out.write(buffer, 0, read);
                            md.update(buffer, 0, read);
                        }
                    }
                }
            }
            moveWithFallback(tempTarget, target);
            return HexFormat.of().formatHex(md.digest());
        } catch (BusinessException e) {
            deleteQuietly(tempTarget);
            throw e;
        } catch (Exception e) {
            deleteQuietly(tempTarget);
            log.error("合并本地分片失败: tempKey={}", tempKey, e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "分片合并失败");
        }
    }

    private void moveWithFallback(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Override
    public void deleteChunks(String bucket, String tempKey) {
        try {
            Path dir = resolveSafePath(".chunks/" + tempKey);
            if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            try (var stream = Files.walk(dir)) {
                stream.sorted((a, b) -> b.compareTo(a))
                        .forEach(this::deleteQuietly);
            }
        } catch (Exception e) {
            log.warn("清理本地分片目录失败: tempKey={}, err={}", tempKey, e.getMessage());
        }
    }

    /**
     * 严格路径边界校验：防止路径穿越、空字节与父目录符号链接逃逸
     */
    public Path resolveSafePath(String objectKey) {
        if (StrUtil.isBlank(objectKey) || objectKey.indexOf('\0') >= 0) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "非法文件路径");
        }
        String rootPath = StrUtil.isBlank(path) ? "./uploads/" : path;
        Path base = Paths.get(rootPath).toAbsolutePath().normalize();
        String relative = objectKey.trim().replaceFirst("^[/\\\\]+", "");
        if (relative.isEmpty()) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "非法文件路径");
        }
        Path target = base.resolve(relative).normalize();
        if (!target.startsWith(base) || target.equals(base)) {
            log.warn("拦截越界本地路径: objectKey={}", objectKey);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "非法文件路径（越界）");
        }
        // 校验已存在的最近祖先目录（含目标自身）的真实物理路径，防止父级符号链接逃逸
        try {
            Path baseReal = Files.exists(base) ? base.toRealPath() : base;
            Path probe = target;
            while (probe != null && !probe.equals(base)) {
                if (Files.exists(probe, LinkOption.NOFOLLOW_LINKS)) {
                    if (Files.isSymbolicLink(probe)) {
                        log.warn("拦截符号链接路径: objectKey={}, link={}", objectKey, probe);
                        throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "非法文件路径（禁止符号链接）");
                    }
                    Path realProbe = probe.toRealPath();
                    if (!realProbe.startsWith(baseReal)) {
                        log.warn("拦截符号链接逃逸路径: objectKey={}, real={}", objectKey, realProbe);
                        throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "非法文件路径（越界）");
                    }
                    break;
                }
                probe = probe.getParent();
            }
        } catch (BusinessException e) {
            throw e;
        } catch (IOException e) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "校验本地存储路径失败");
        }
        return target;
    }

    private void deleteQuietly(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
        }
    }

    /**
     * 有界输入流（用于 Range 分段读取）
     */
    private static final class BoundedInputStream extends InputStream {
        private final InputStream delegate;
        private long remaining;

        BoundedInputStream(InputStream delegate, long maxBytes) {
            this.delegate = delegate;
            this.remaining = maxBytes;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int b = delegate.read();
            if (b != -1) {
                remaining--;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int toRead = (int) Math.min(len, remaining);
            int n = delegate.read(b, off, toRead);
            if (n > 0) {
                remaining -= n;
            }
            return n;
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }
}
