package com.sk.boot.support.file.service;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.config.property.FileStorageProperties;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.file.mapper.BizAttachmentMapper;
import com.sk.boot.support.file.mapper.SysFileChunkSessionMapper;
import com.sk.boot.support.file.mapper.SysFileFolderMapper;
import com.sk.boot.support.file.mapper.SysFileObjectMapper;
import com.sk.boot.support.file.mapper.SysFileVersionMapper;
import com.sk.boot.support.file.model.dto.BatchDownloadDTO;
import com.sk.boot.support.file.model.dto.FileUploadCompleteDTO;
import com.sk.boot.support.file.model.dto.FileUploadInitDTO;
import com.sk.boot.support.file.model.entity.BizAttachment;
import com.sk.boot.support.file.model.entity.SysFileChunkSession;
import com.sk.boot.support.file.model.entity.SysFileFolder;
import com.sk.boot.support.file.model.entity.SysFileObject;
import com.sk.boot.support.file.model.entity.SysFileVersion;
import com.sk.boot.support.file.model.vo.FileUploadInitVO;
import com.sk.boot.support.file.model.vo.FileVersionVO;
import com.sk.boot.support.file.security.FilePermissionService;
import com.sk.boot.support.file.security.FileSecurityValidator;
import com.sk.boot.support.file.spi.BizAttachmentHandler;
import com.sk.boot.support.file.spi.BizAttachmentHandlerRegistry;
import com.sk.boot.support.file.spi.StorageProvider;
import com.sk.boot.support.file.spi.StorageProviderRouter;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.UserService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RBitSet;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 通用文件中心核心服务
 *
 * <p>提供内容寻址去重、分片断点续传、秒传、预签名直传、多存储精确回源路由、
 * 增量版本链、Range 断点下载、流式 ZIP 打包下载与严格权限隔离校验。
 *
 * @author sk
 */
@Slf4j
@Service
public class FileCenterService {

    private static final String CHUNK_BITMAP_PREFIX = "file:chunk:bitmap:";
    private static final String MERGE_LOCK_PREFIX = "file:merge:";
    private static final String CAS_LOCK_PREFIX = "file:cas:";
    private static final String VERSION_LOCK_PREFIX = "file:version:";
    private static final String USER_CHUNK_INFLIGHT_PREFIX = "file:chunk:inflight:";
    private static final int STREAM_BUFFER_SIZE = 64 * 1024;
    private static final int MAX_INLINE_PRESIGNED_URLS = 200;

    private final SysFileObjectMapper fileObjectMapper;
    private final SysFileVersionMapper fileVersionMapper;
    private final SysFileChunkSessionMapper chunkSessionMapper;
    private final SysFileFolderMapper folderMapper;
    private final BizAttachmentMapper bizAttachmentMapper;
    private final StorageProviderRouter storageRouter;
    private final FileSecurityValidator securityValidator;
    private final FileStorageProperties fileStorageProperties;
    private final BizAttachmentHandlerRegistry attachmentHandlerRegistry;
    private final FilePermissionService filePermissionService;
    private final ObjectProvider<RedissonClient> redissonProvider;
    private final ObjectProvider<PlatformTransactionManager> transactionManagerProvider;
    private final ObjectProvider<UserService> userServiceProvider;

    @Autowired
    public FileCenterService(SysFileObjectMapper fileObjectMapper,
                             SysFileVersionMapper fileVersionMapper,
                             SysFileChunkSessionMapper chunkSessionMapper,
                             SysFileFolderMapper folderMapper,
                             BizAttachmentMapper bizAttachmentMapper,
                             StorageProviderRouter storageRouter,
                             FileSecurityValidator securityValidator,
                             FileStorageProperties fileStorageProperties,
                             BizAttachmentHandlerRegistry attachmentHandlerRegistry,
                             FilePermissionService filePermissionService,
                             ObjectProvider<RedissonClient> redissonProvider,
                             ObjectProvider<PlatformTransactionManager> transactionManagerProvider,
                             ObjectProvider<UserService> userServiceProvider) {
        this.fileObjectMapper = fileObjectMapper;
        this.fileVersionMapper = fileVersionMapper;
        this.chunkSessionMapper = chunkSessionMapper;
        this.folderMapper = folderMapper;
        this.bizAttachmentMapper = bizAttachmentMapper;
        this.storageRouter = storageRouter;
        this.securityValidator = securityValidator;
        this.fileStorageProperties = fileStorageProperties;
        this.attachmentHandlerRegistry = attachmentHandlerRegistry;
        this.filePermissionService = filePermissionService;
        this.redissonProvider = redissonProvider;
        this.transactionManagerProvider = transactionManagerProvider;
        this.userServiceProvider = userServiceProvider;
    }

    /** 兼容既有单元测试的 12 参构造函数 */
    public FileCenterService(SysFileObjectMapper fileObjectMapper,
                             SysFileVersionMapper fileVersionMapper,
                             SysFileChunkSessionMapper chunkSessionMapper,
                             SysFileFolderMapper folderMapper,
                             BizAttachmentMapper bizAttachmentMapper,
                             StorageProviderRouter storageRouter,
                             FileSecurityValidator securityValidator,
                             FileStorageProperties fileStorageProperties,
                             BizAttachmentHandlerRegistry attachmentHandlerRegistry,
                             FilePermissionService filePermissionService,
                             ObjectProvider<RedissonClient> redissonProvider,
                             ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
        this(fileObjectMapper, fileVersionMapper, chunkSessionMapper, folderMapper, bizAttachmentMapper,
                storageRouter, securityValidator, fileStorageProperties, attachmentHandlerRegistry,
                filePermissionService, redissonProvider, transactionManagerProvider, null);
    }

    /** 单机模式（无 Redisson）下的用户并发分片限流信号量缓存 */
    private final Map<Long, Semaphore> localChunkSemaphores = new ConcurrentHashMap<>();

    /**
     * 预检：秒传命中 / 断点续传查询 / 新建分片会话
     */
    public FileUploadInitVO initUpload(FileUploadInitDTO dto) {
        Set<String> bizAllowed = resolveBizAllowedExtensions(dto.getBizType());
        String ext = securityValidator.validateAndExtractExt(dto.getFileName(), bizAllowed);
        securityValidator.validateFileSize(dto.getFileSize());
        String sha256 = dto.getSha256().trim().toLowerCase(Locale.ROOT);
        String safeName = securityValidator.sanitizeFileName(dto.getFileName());
        Long userId = SecurityUtils.getUserId();

        // 上传前置权限校验（目标目录写权限 + 业务单据写权限）
        if (dto.getFolderId() != null && dto.getFolderId() > 0) {
            filePermissionService.checkFolderPermission(dto.getFolderId(), FilePermissionService.Action.WRITE);
        }
        if (StrUtil.isNotBlank(dto.getBizType()) && dto.getBizId() != null) {
            filePermissionService.checkBizPermission(dto.getBizType(), dto.getBizId(), FilePermissionService.Action.WRITE);
        }

        // 1. 命中物理对象 -> 秒传（加 CAS 锁防止与孤儿清理竞态，并校验实际文件头魔数防改后缀绕过）
        FileUploadInitVO instantVo = tryInstantUpload(dto, sha256, safeName, ext, userId);
        if (instantVo != null) {
            return instantVo;
        }

        StorageProvider defaultProvider = storageRouter.getDefaultProvider();

        // 2. 命中当前用户未过期的同存储分片会话 -> 断点续传（严格按 createBy 隔离防跨用户劫持）
        LambdaQueryWrapper<SysFileChunkSession> sessionQuery = new LambdaQueryWrapper<SysFileChunkSession>()
                .eq(SysFileChunkSession::getSha256, sha256)
                .eq(SysFileChunkSession::getFileSize, dto.getFileSize())
                .eq(SysFileChunkSession::getStorageType, defaultProvider.getStorageType())
                .in(SysFileChunkSession::getStatus, List.of("INIT", "UPLOADING"))
                .gt(SysFileChunkSession::getExpireTime, LocalDateTime.now())
                .orderByDesc(SysFileChunkSession::getId)
                .last("LIMIT 1");
        if (userId != null) {
            sessionQuery.eq(SysFileChunkSession::getCreateBy, userId);
        } else {
            sessionQuery.isNull(SysFileChunkSession::getCreateBy);
        }
        SysFileChunkSession existingSession = chunkSessionMapper.selectOne(sessionQuery);

        if (existingSession != null) {
            List<Integer> uploaded = queryUploadedChunks(existingSession);
            StorageProvider sessionProvider = storageRouter.getProvider(existingSession.getStorageType());
            return buildChunkInitVO(existingSession, uploaded, sessionProvider);
        }

        // 3. 创建全新分片会话
        long defaultChunkSize = fileStorageProperties.getUpload() != null
                ? fileStorageProperties.getUpload().getChunkSize() : 5L * 1024 * 1024;
        long chunkSize = (dto.getChunkSize() != null && dto.getChunkSize() > 0)
                ? dto.getChunkSize() : defaultChunkSize;
        int totalChunks = (int) Math.ceil((double) dto.getFileSize() / chunkSize);
        int maxChunks = fileStorageProperties.getUpload() != null
                ? fileStorageProperties.getUpload().getMaxChunks() : 2000;
        if (totalChunks > maxChunks) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION,
                    "分片数(" + totalChunks + ")超出最大限制(" + maxChunks + ")");
        }

        String uploadId = IdUtil.fastSimpleUUID();
        int expireHours = fileStorageProperties.getUpload() != null
                ? fileStorageProperties.getUpload().getChunkExpireHours() : 24;

        SysFileChunkSession session = new SysFileChunkSession();
        session.setUploadId(uploadId);
        session.setSha256(sha256);
        session.setFileSize(dto.getFileSize());
        session.setFileName(safeName);
        session.setMimeType(StrUtil.blankToDefault(dto.getMimeType(), "application/octet-stream"));
        session.setChunkSize(chunkSize);
        session.setTotalChunks(totalChunks);
        session.setStorageType(defaultProvider.getStorageType());
        session.setBucket(defaultProvider.getDefaultBucket());
        session.setTempKey(uploadId);
        session.setStatus("INIT");
        session.setExpireTime(LocalDateTime.now().plusHours(expireHours));
        session.setCreateBy(userId);
        chunkSessionMapper.insert(session);

        return buildChunkInitVO(session, Collections.emptyList(), defaultProvider);
    }

    private FileUploadInitVO tryInstantUpload(FileUploadInitDTO dto, String sha256,
                                              String safeName, String ext, Long userId) {
        SysFileObject candidate = findObjectBySha256AndSize(sha256, dto.getFileSize());
        if (candidate == null) {
            return null;
        }
        RedissonClient redisson = redissonProvider.getIfAvailable();
        RLock casLock = redisson != null ? redisson.getLock(CAS_LOCK_PREFIX + sha256 + ":" + dto.getFileSize()) : null;
        boolean locked = false;
        try {
            if (casLock != null) {
                locked = casLock.tryLock(5, 30, TimeUnit.SECONDS);
                if (!locked) {
                    return null;
                }
            }
            SysFileObject existingObj = findObjectBySha256AndSize(sha256, dto.getFileSize());
            if (existingObj == null) {
                return null;
            }
            StorageProvider provider = storageRouter.getProvider(existingObj.getStorageType());
            if (!provider.objectExists(existingObj.getBucket(), existingObj.getObjectKey())) {
                return null;
            }
            // 秒传防改后缀绕过：读取物理对象前 64 字节执行魔数校验
            validateStoredObjectMagic(provider, existingObj.getBucket(), existingObj.getObjectKey(), ext);

            FileVersionVO versionVO = executeInTx(() -> {
                incrementRefCount(existingObj.getId());
                SysFileVersion version = createInitialVersion(
                        existingObj.getId(), safeName, ext, "UPLOAD", "秒传", dto.getFolderId(), userId);
                bindIfRequested(dto.getBizType(), dto.getBizId(), dto.getSlotKey(), version.getFileGroupId(), userId);
                return toVersionVO(version, existingObj);
            });
            return FileUploadInitVO.builder()
                    .instant(true)
                    .storageType(existingObj.getStorageType())
                    .file(versionVO)
                    .build();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "秒传校验被中断");
        } finally {
            if (casLock != null && locked && casLock.isHeldByCurrentThread()) {
                casLock.unlock();
            }
        }
    }

    private FileUploadInitVO buildChunkInitVO(SysFileChunkSession session, List<Integer> uploaded, StorageProvider provider) {
        boolean presignedEnabled = fileStorageProperties.getUpload() != null
                && fileStorageProperties.getUpload().isPresignedUploadEnabled();
        String uploadMode = "SERVER";
        Map<Integer, String> presignedUrls = null;

        if (presignedEnabled) {
            int ttl = fileStorageProperties.getUpload().getPresignedUrlExpireSeconds();
            String probe = provider.getPresignedPutChunkUrl(session.getBucket(), session.getTempKey(), 0, ttl);
            if (StrUtil.isNotBlank(probe)) {
                uploadMode = "PRESIGNED";
                if (session.getTotalChunks() <= MAX_INLINE_PRESIGNED_URLS) {
                    Set<Integer> doneSet = new HashSet<>(uploaded);
                    presignedUrls = new LinkedHashMap<>();
                    for (int i = 0; i < session.getTotalChunks(); i++) {
                        if (!doneSet.contains(i)) {
                            String url = (i == 0) ? probe
                                    : provider.getPresignedPutChunkUrl(session.getBucket(), session.getTempKey(), i, ttl);
                            if (StrUtil.isNotBlank(url)) {
                                presignedUrls.put(i, url);
                            }
                        }
                    }
                }
            }
        }

        return FileUploadInitVO.builder()
                .instant(false)
                .uploadId(session.getUploadId())
                .chunkSize(session.getChunkSize())
                .totalChunks(session.getTotalChunks())
                .uploadedChunks(uploaded)
                .storageType(session.getStorageType())
                .uploadMode(uploadMode)
                .presignedChunkUrls(presignedUrls)
                .build();
    }

    /**
     * 按需获取单个分片的预签名 PUT 直传 URL（支持大文件 > 200 片直传对象存储）
     */
    public String getPresignedChunkPutUrl(String uploadId, int chunkIndex) {
        SysFileChunkSession session = requireOwnedActiveSession(uploadId);
        if (chunkIndex < 0 || chunkIndex >= session.getTotalChunks()) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "分片索引越界: " + chunkIndex);
        }
        int ttl = fileStorageProperties.getUpload() != null
                ? fileStorageProperties.getUpload().getPresignedUrlExpireSeconds() : 300;
        StorageProvider provider = storageRouter.getProvider(session.getStorageType());
        String url = provider.getPresignedPutChunkUrl(session.getBucket(), session.getTempKey(), chunkIndex, ttl);
        if (StrUtil.isBlank(url)) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "当前存储驱动不支持预签名分片直传");
        }
        return url;
    }

    /**
     * 上传单个分片（严格校验会话归属、分片字节长度、单用户并发限流与首片魔数）
     */
    public void uploadChunk(String uploadId, int chunkIndex, MultipartFile file) {
        SysFileChunkSession session = requireOwnedActiveSession(uploadId);
        if (chunkIndex < 0 || chunkIndex >= session.getTotalChunks()) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "分片索引越界: " + chunkIndex);
        }
        if (file == null || file.getSize() <= 0) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "分片内容不能为空");
        }

        // 校验精确分片大小（防空分片绕过魔数 & 防虚报 fileSize 绕过 maxFileSize）
        long expectedSize = computeExpectedChunkSize(session, chunkIndex);
        if (file.getSize() != expectedSize) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION,
                    "分片大小非法（分片 " + chunkIndex + " 期望 " + expectedSize + " 字节，实际 " + file.getSize() + " 字节）");
        }

        String ext = securityValidator.validateAndExtractExt(session.getFileName());
        Long userId = SecurityUtils.getUserId();
        boolean permitAcquired = acquireUserChunkPermit(userId);
        if (!permitAcquired) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "当前并发上传分片数过多，请稍后重试");
        }

        try (InputStream in = file.getInputStream()) {
            if (chunkIndex == 0) {
                byte[] header = new byte[64];
                int len = readFullyUpTo(in, header);
                securityValidator.validateMagicNumber(ext, header, len);
                try (InputStream fullStream = file.getInputStream()) {
                    StorageProvider provider = storageRouter.getProvider(session.getStorageType());
                    provider.putChunk(session.getBucket(), session.getTempKey(), chunkIndex, fullStream, file.getSize());
                }
            } else {
                StorageProvider provider = storageRouter.getProvider(session.getStorageType());
                provider.putChunk(session.getBucket(), session.getTempKey(), chunkIndex, in, file.getSize());
            }
        } catch (BusinessException e) {
            throw e;
        } catch (IOException e) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "读取分片流失败");
        } finally {
            releaseUserChunkPermit(userId);
        }

        markChunkUploaded(uploadId, chunkIndex, session.getExpireTime());
        if ("INIT".equals(session.getStatus())) {
            chunkSessionMapper.update(null, new LambdaUpdateWrapper<SysFileChunkSession>()
                    .eq(SysFileChunkSession::getId, session.getId())
                    .eq(SysFileChunkSession::getStatus, "INIT")
                    .set(SysFileChunkSession::getStatus, "UPLOADING"));
        }
    }

    /**
     * 合并分片落库（分布式锁包裹事务，确保事务提交后才清理临时分片并释放锁）
     */
    public FileVersionVO completeUpload(FileUploadCompleteDTO dto) {
        RedissonClient redisson = redissonProvider.getIfAvailable();
        RLock lock = redisson != null ? redisson.getLock(MERGE_LOCK_PREFIX + dto.getUploadId()) : null;
        boolean locked = false;
        String createdTargetKey = null;
        StorageProvider createdProvider = null;
        String createdBucket = null;

        try {
            if (lock != null) {
                locked = lock.tryLock(10, 60, TimeUnit.SECONDS);
                if (!locked) {
                    throw new BusinessException(ResultCode.SYSTEM_ERROR, "分片正在合并中，请勿重复提交");
                }
            }

            SysFileChunkSession session = requireOwnedActiveSession(dto.getUploadId());

            // 前置校验目标目录与业务单据写权限
            if (dto.getFolderId() != null && dto.getFolderId() > 0) {
                filePermissionService.checkFolderPermission(dto.getFolderId(), FilePermissionService.Action.WRITE);
            }
            if (StrUtil.isNotBlank(dto.getBizType()) && dto.getBizId() != null) {
                filePermissionService.checkBizPermission(dto.getBizType(), dto.getBizId(), FilePermissionService.Action.WRITE);
            }

            StorageProvider provider = storageRouter.getProvider(session.getStorageType());
            List<Integer> uploaded = provider.listUploadedChunks(
                    session.getBucket(), session.getTempKey(), session.getTotalChunks());
            if (uploaded.size() < session.getTotalChunks()) {
                throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION,
                        "分片尚未上传完整（已上传 " + uploaded.size() + "/" + session.getTotalChunks() + "）");
            }

            Set<String> bizAllowed = resolveBizAllowedExtensions(dto.getBizType());
            String ext = securityValidator.validateAndExtractExt(session.getFileName(), bizAllowed);
            String dateFolder = DateUtil.format(LocalDateTime.now(), "yyyyMMdd");
            String targetKey = dateFolder + "/" + IdUtil.simpleUUID() + "." + ext;

            String computedSha256 = provider.mergeChunks(
                    session.getBucket(), session.getTempKey(), session.getTotalChunks(), targetKey, session.getMimeType());
            createdTargetKey = targetKey;
            createdProvider = provider;
            createdBucket = session.getBucket();

            long actualSize;
            byte[] header = new byte[64];
            int headLen;

            if (StrUtil.isBlank(computedSha256)) {
                // 单次流式扫描：同时获取真实字节数、前 64 字节魔数与 SHA-256
                StreamAudit audit = auditStoredObject(provider, session.getBucket(), targetKey);
                computedSha256 = audit.sha256;
                actualSize = audit.actualSize;
                header = audit.header;
                headLen = audit.headerLen;
            } else {
                actualSize = provider.getObjectSize(session.getBucket(), targetKey);
                try (InputStream headIn = provider.getObjectStream(session.getBucket(), targetKey, 0L, 63L)) {
                    headLen = readFullyUpTo(headIn, header);
                }
            }

            // 强制校验合并后真实大小与魔数、SHA-256
            if (actualSize <= 0 || actualSize != session.getFileSize()) {
                provider.deleteObject(session.getBucket(), targetKey);
                createdTargetKey = null;
                throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION,
                        "合并后文件大小(" + actualSize + ")与声明大小(" + session.getFileSize() + ")不一致");
            }
            securityValidator.validateFileSize(actualSize);
            try {
                securityValidator.validateMagicNumber(ext, header, headLen);
            } catch (BusinessException e) {
                provider.deleteObject(session.getBucket(), targetKey);
                createdTargetKey = null;
                throw e;
            }
            if (!session.getSha256().equalsIgnoreCase(computedSha256)) {
                provider.deleteObject(session.getBucket(), targetKey);
                createdTargetKey = null;
                throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "文件合并后 SHA-256 校验不一致");
            }

            final String finalTargetKey = targetKey;
            final long finalSize = actualSize;
            final Long userId = SecurityUtils.getUserId();

            // 在锁内提交事务：保证锁释放前事务已提交落盘
            FileVersionVO vo = executeInTx(() -> {
                SysFileObject fileObj = persistOrReuseObject(
                        session.getSha256(), finalSize, session.getStorageType(),
                        session.getBucket(), finalTargetKey, session.getMimeType(), provider);
                SysFileVersion version = createInitialVersion(
                        fileObj.getId(), session.getFileName(), ext, "UPLOAD",
                        StrUtil.blankToDefault(dto.getChangeSummary(), "分片上传"),
                        dto.getFolderId(), userId);
                bindIfRequested(dto.getBizType(), dto.getBizId(), dto.getSlotKey(), version.getFileGroupId(), userId);
                chunkSessionMapper.update(null, new LambdaUpdateWrapper<SysFileChunkSession>()
                        .eq(SysFileChunkSession::getId, session.getId())
                        .set(SysFileChunkSession::getStatus, "COMPLETED"));
                return toVersionVO(version, fileObj);
            });

            // 事务已提交成功，清理新创建标记与临时分片/位图
            createdTargetKey = null;
            provider.deleteChunks(session.getBucket(), session.getTempKey());
            clearChunkBitmap(dto.getUploadId());
            return vo;
        } catch (BusinessException e) {
            if (createdTargetKey != null && createdProvider != null) {
                createdProvider.deleteObject(createdBucket, createdTargetKey);
            }
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "分片合并被中断");
        } catch (IOException e) {
            if (createdTargetKey != null && createdProvider != null) {
                createdProvider.deleteObject(createdBucket, createdTargetKey);
            }
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "校验合并文件头失败");
        } finally {
            if (lock != null && locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 小文件流式直传（单次读取 MultipartFile 流至临时文件计算魔数与 SHA-256，防堆内存膨胀与多次读流）
     */
    @Transactional(rollbackFor = Exception.class)
    public FileVersionVO uploadDirect(MultipartFile file, Long folderId, String bizType, Long bizId, String slotKey) {
        if (file == null || file.getSize() <= 0) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "上传文件不能为空");
        }
        Set<String> bizAllowed = resolveBizAllowedExtensions(bizType);
        String ext = securityValidator.validateAndExtractExt(file.getOriginalFilename(), bizAllowed);
        securityValidator.validateFileSize(file.getSize());
        String safeName = securityValidator.sanitizeFileName(file.getOriginalFilename());
        Long userId = SecurityUtils.getUserId();

        if (folderId != null && folderId > 0) {
            filePermissionService.checkFolderPermission(folderId, FilePermissionService.Action.WRITE);
        }
        if (StrUtil.isNotBlank(bizType) && bizId != null) {
            filePermissionService.checkBizPermission(bizType, bizId, FilePermissionService.Action.WRITE);
        }

        Path tempFile = null;
        try {
            tempFile = Files.createTempFile("skboot-direct-", "." + ext);
            byte[] header = new byte[64];
            int headLen = 0;
            long actualSize = 0L;
            MessageDigest md = MessageDigest.getInstance("SHA-256");

            // 单次流式遍历：同步捕获文件头魔数、计算 SHA-256、统计真实大小并落盘临时缓冲文件
            try (InputStream in = file.getInputStream();
                 OutputStream out = Files.newOutputStream(tempFile)) {
                byte[] buf = new byte[STREAM_BUFFER_SIZE];
                int r;
                while ((r = in.read(buf)) != -1) {
                    if (headLen < header.length) {
                        int copy = Math.min(header.length - headLen, r);
                        System.arraycopy(buf, 0, header, headLen, copy);
                        headLen += copy;
                    }
                    md.update(buf, 0, r);
                    out.write(buf, 0, r);
                    actualSize += r;
                }
            }

            securityValidator.validateFileSize(actualSize);
            securityValidator.validateMagicNumber(ext, header, headLen);
            String sha256 = HexFormat.of().formatHex(md.digest());

            SysFileObject existingObj = findObjectBySha256AndSize(sha256, actualSize);
            SysFileObject fileObj;
            if (existingObj != null && storageRouter.getProvider(existingObj.getStorageType())
                    .objectExists(existingObj.getBucket(), existingObj.getObjectKey())) {
                incrementRefCount(existingObj.getId());
                fileObj = existingObj;
            } else {
                StorageProvider provider = storageRouter.getDefaultProvider();
                String dateFolder = DateUtil.format(LocalDateTime.now(), "yyyyMMdd");
                String objectKey = dateFolder + "/" + IdUtil.simpleUUID() + "." + ext;
                String mime = StrUtil.blankToDefault(file.getContentType(), "application/octet-stream");
                try (InputStream in = Files.newInputStream(tempFile)) {
                    String bucket = provider.putObject(objectKey, in, actualSize, mime);
                    fileObj = persistOrReuseObject(sha256, actualSize, provider.getStorageType(), bucket, objectKey, mime, provider);
                }
            }

            SysFileVersion version = createInitialVersion(fileObj.getId(), safeName, ext, "UPLOAD", "直接上传", folderId, userId);
            bindIfRequested(bizType, bizId, slotKey, version.getFileGroupId(), userId);
            return toVersionVO(version, fileObj);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("流式直传失败: fileName={}", file.getOriginalFilename(), e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "上传文件失败");
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * 由后端内部流生成新文件（如打印归档 PRINT、DocOnline 回调 DOCONLINE_EDIT）
     */
    @Transactional(rollbackFor = Exception.class)
    public FileVersionVO saveFromStream(Long existingFileGroupId, InputStream inputStream, long size,
                                        String fileName, String mimeType, String sourceType,
                                        String changeSummary, Long folderId) {
        return saveFromStreamInternal(existingFileGroupId, inputStream, size, fileName, mimeType,
                sourceType, changeSummary, folderId, false, null).version();
    }

    /**
     * 流式保存并在内容未变化时复用最新版本（供 DocOnline 回调与主动同步避免冗余递增版本）
     */
    @Transactional(rollbackFor = Exception.class)
    public SaveStreamResult saveFromStreamIfChanged(Long existingFileGroupId, InputStream inputStream, long size,
                                                    String fileName, String mimeType, String sourceType,
                                                    String changeSummary, Long folderId, Long operatorId) {
        return saveFromStreamInternal(existingFileGroupId, inputStream, size, fileName, mimeType,
                sourceType, changeSummary, folderId, true, operatorId);
    }

    public record SaveStreamResult(FileVersionVO version, boolean changed) {
    }

    private SaveStreamResult saveFromStreamInternal(Long existingFileGroupId, InputStream inputStream, long size,
                                                    String fileName, String mimeType, String sourceType,
                                                    String changeSummary, Long folderId,
                                                    boolean skipIfUnchanged, Long overrideUserId) {
        String safeName = securityValidator.sanitizeFileName(fileName);
        String ext = securityValidator.validateAndExtractExt(safeName);
        Long userId = overrideUserId != null ? overrideUserId : SecurityUtils.getUserId();

        StorageProvider provider = storageRouter.getDefaultProvider();
        String dateFolder = DateUtil.format(LocalDateTime.now(), "yyyyMMdd");
        String tempObjectKey = dateFolder + "/" + IdUtil.simpleUUID() + "." + ext;
        String bucket = null;
        boolean written = false;

        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            DigestInputStream digestStream = new DigestInputStream(inputStream, md);
            CountingHeaderInputStream countingStream = new CountingHeaderInputStream(digestStream);

            bucket = provider.putObject(tempObjectKey, countingStream, size, mimeType);
            written = true;

            long actualSize = countingStream.getBytesRead();
            if (actualSize <= 0 && size > 0) {
                actualSize = size;
            }
            String sha256 = HexFormat.of().formatHex(md.digest());

            // 校验真实字节数与文件头魔数
            securityValidator.validateFileSize(actualSize);
            securityValidator.validateMagicNumber(ext, countingStream.getHeader(), countingStream.getHeaderLen());

            // 内容无变化时直接清理刚写入的临时对象并返回现有最新版本
            if (skipIfUnchanged && existingFileGroupId != null) {
                SysFileVersion latest = fileVersionMapper.selectOne(new LambdaQueryWrapper<SysFileVersion>()
                        .eq(SysFileVersion::getFileGroupId, existingFileGroupId)
                        .eq(SysFileVersion::getIsLatest, 1)
                        .last("LIMIT 1"));
                if (latest != null) {
                    SysFileObject latestObj = fileObjectMapper.selectById(latest.getObjectId());
                    if (latestObj != null
                            && sha256.equalsIgnoreCase(latestObj.getSha256())
                            && Objects.equals(actualSize, latestObj.getFileSize())) {
                        provider.deleteObject(bucket, tempObjectKey);
                        written = false;
                        return new SaveStreamResult(toVersionVO(latest, latestObj), false);
                    }
                }
            }

            SysFileObject fileObj = persistOrReuseObject(
                    sha256, actualSize, provider.getStorageType(), bucket, tempObjectKey,
                    StrUtil.blankToDefault(mimeType, "application/octet-stream"), provider);
            written = false;

            SysFileVersion version;
            if (existingFileGroupId == null) {
                version = createInitialVersion(fileObj.getId(), safeName, ext, sourceType, changeSummary, folderId, userId);
            } else {
                version = appendNewVersion(existingFileGroupId, fileObj.getId(), safeName, ext, sourceType, changeSummary, userId);
            }
            return new SaveStreamResult(toVersionVO(version, fileObj), true);
        } catch (BusinessException e) {
            if (written && bucket != null) {
                provider.deleteObject(bucket, tempObjectKey);
            }
            throw e;
        } catch (Exception e) {
            if (written && bucket != null) {
                provider.deleteObject(bucket, tempObjectKey);
            }
            log.error("流式保存文件失败: fileName={}", fileName, e);
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "保存文件失败");
        }
    }

    /**
     * 鉴权 + Range 断点续传下载
     */
    public void downloadFile(Long fileGroupId, Long versionId, boolean inline,
                             String rangeHeader, HttpServletResponse response) throws IOException {
        checkFilePermission(fileGroupId, PermissionAction.READ);
        SysFileVersion version = resolveVersion(fileGroupId, versionId);
        SysFileObject fileObj = fileObjectMapper.selectById(version.getObjectId());
        if (fileObj == null) {
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "物理文件对象不存在");
        }

        StorageProvider provider = storageRouter.getProvider(fileObj.getStorageType());
        long totalSize = fileObj.getFileSize() != null ? fileObj.getFileSize() : 0L;

        Long rangeStart = null;
        Long rangeEnd = null;
        boolean isPartial = false;

        if (StrUtil.isNotBlank(rangeHeader) && rangeHeader.startsWith("bytes=") && totalSize > 0) {
            String spec = rangeHeader.substring("bytes=".length()).trim();
            int comma = spec.indexOf(',');
            if (comma > 0) {
                spec = spec.substring(0, comma);
            }
            String[] parts = spec.split("-", -1);
            if (parts.length != 2) {
                writeRangeNotSatisfiable(response, totalSize);
                return;
            }
            try {
                if (StrUtil.isNotBlank(parts[0])) {
                    rangeStart = Long.parseLong(parts[0].trim());
                    rangeEnd = StrUtil.isNotBlank(parts[1]) ? Long.parseLong(parts[1].trim()) : totalSize - 1;
                } else if (StrUtil.isNotBlank(parts[1])) {
                    long suffixLen = Long.parseLong(parts[1].trim());
                    if (suffixLen <= 0) {
                        writeRangeNotSatisfiable(response, totalSize);
                        return;
                    }
                    rangeStart = Math.max(0, totalSize - suffixLen);
                    rangeEnd = totalSize - 1;
                } else {
                    writeRangeNotSatisfiable(response, totalSize);
                    return;
                }
            } catch (NumberFormatException e) {
                writeRangeNotSatisfiable(response, totalSize);
                return;
            }
            if (rangeStart < 0 || rangeStart >= totalSize || rangeEnd < rangeStart) {
                writeRangeNotSatisfiable(response, totalSize);
                return;
            }
            if (rangeEnd >= totalSize) {
                rangeEnd = totalSize - 1;
            }
            isPartial = true;
        }

        response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                securityValidator.buildContentDisposition(version.getOriginalName(), inline));
        response.setContentType(resolveContentType(version.getExt(), fileObj.getMimeType()));

        if (isPartial) {
            long contentLen = rangeEnd - rangeStart + 1;
            response.setStatus(HttpStatus.PARTIAL_CONTENT.value());
            response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes " + rangeStart + "-" + rangeEnd + "/" + totalSize);
            response.setContentLengthLong(contentLen);
        } else if (totalSize > 0) {
            response.setContentLengthLong(totalSize);
        }

        try (InputStream in = provider.getObjectStream(fileObj.getBucket(), fileObj.getObjectKey(), rangeStart, rangeEnd);
             OutputStream out = response.getOutputStream()) {
            byte[] buf = new byte[STREAM_BUFFER_SIZE];
            int len;
            while ((len = in.read(buf)) != -1) {
                out.write(buf, 0, len);
            }
            out.flush();
        }
    }

    private void writeRangeNotSatisfiable(HttpServletResponse response, long totalSize) {
        response.setStatus(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE.value());
        response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + totalSize);
    }

    /** 兜底推断常见文件 MIME 类型，避免历史上传以 application/octet-stream 落库导致浏览器无法在线预览 PDF/图片/文本 */
    private String resolveContentType(String ext, String storedMime) {
        if (StrUtil.isNotBlank(storedMime) && !"application/octet-stream".equalsIgnoreCase(storedMime.trim())) {
            return storedMime;
        }
        String lower = StrUtil.blankToDefault(ext, "").toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "pdf" -> "application/pdf";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "bmp" -> "image/bmp";
            case "webp" -> "image/webp";
            case "txt", "md", "csv" -> "text/plain; charset=UTF-8";
            case "json" -> "application/json; charset=UTF-8";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            default -> "application/octet-stream";
        };
    }

    /**
     * 流式批量打包 ZIP 下载（先完成全部权限与元数据预检后再打开响应流，边压缩边输出）
     */
    public void batchDownloadZip(BatchDownloadDTO dto, HttpServletResponse response) throws IOException {
        List<Long> groupIds = new ArrayList<>();
        if (dto.getFileGroupIds() != null && !dto.getFileGroupIds().isEmpty()) {
            groupIds.addAll(dto.getFileGroupIds());
        } else if (StrUtil.isNotBlank(dto.getBizType()) && dto.getBizId() != null) {
            filePermissionService.checkBizPermission(dto.getBizType(), dto.getBizId(), FilePermissionService.Action.READ);
            LambdaQueryWrapper<BizAttachment> wrapper = new LambdaQueryWrapper<BizAttachment>()
                    .eq(BizAttachment::getBizType, dto.getBizType())
                    .eq(BizAttachment::getBizId, dto.getBizId())
                    .orderByAsc(BizAttachment::getSortOrder);
            if (StrUtil.isNotBlank(dto.getSlotKey())) {
                wrapper.eq(BizAttachment::getSlotKey, dto.getSlotKey());
            }
            bizAttachmentMapper.selectList(wrapper).forEach(a -> groupIds.add(a.getFileGroupId()));
        }

        if (groupIds.isEmpty()) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "未指定需要打包下载的文件");
        }
        int maxFiles = fileStorageProperties.getUpload() != null
                ? fileStorageProperties.getUpload().getMaxBatchDownloadFiles() : 100;
        if (groupIds.size() > maxFiles) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR,
                    "单次批量打包文件数不能超过 " + maxFiles + " 个");
        }

        // 1. 预检全部文件的权限与元数据（任一越权或缺失在提交响应流前抛标准 JSON 错误）
        record ZipItem(String entryName, SysFileObject fileObj) {
        }
        List<ZipItem> items = new ArrayList<>(groupIds.size());
        Set<String> usedNames = new HashSet<>();
        for (Long groupId : groupIds) {
            checkFilePermission(groupId, PermissionAction.READ);
            SysFileVersion version = resolveVersion(groupId, null);
            SysFileObject fileObj = fileObjectMapper.selectById(version.getObjectId());
            if (fileObj == null) {
                throw new BusinessException(ResultCode.SYSTEM_ERROR, "物理文件对象不存在: " + version.getOriginalName());
            }
            String entryName = deduplicateZipEntryName(version.getOriginalName(), usedNames);
            items.add(new ZipItem(entryName, fileObj));
        }

        // 2. 全部校验通过后再设置响应头并流式写出 ZIP
        String zipName = StrUtil.blankToDefault(dto.getZipName(), "attachments") + ".zip";
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, securityValidator.buildContentDisposition(zipName, false));

        try (ZipOutputStream zos = new ZipOutputStream(response.getOutputStream(), StandardCharsets.UTF_8)) {
            byte[] buf = new byte[STREAM_BUFFER_SIZE];
            for (ZipItem item : items) {
                zos.putNextEntry(new ZipEntry(item.entryName()));
                StorageProvider provider = storageRouter.getProvider(item.fileObj().getStorageType());
                try (InputStream in = provider.getObjectStream(item.fileObj().getBucket(), item.fileObj().getObjectKey(), null, null)) {
                    int len;
                    while ((len = in.read(buf)) != -1) {
                        zos.write(buf, 0, len);
                    }
                }
                zos.closeEntry();
            }
            zos.finish();
        }
    }

    /**
     * 查询文件版本历史列表（批量装配物理对象消除 N+1）
     */
    public List<FileVersionVO> listVersions(Long fileGroupId) {
        checkFilePermission(fileGroupId, PermissionAction.READ);
        List<SysFileVersion> versions = fileVersionMapper.selectList(
                new LambdaQueryWrapper<SysFileVersion>()
                        .eq(SysFileVersion::getFileGroupId, fileGroupId)
                        .orderByDesc(SysFileVersion::getVersionNo));
        return toVersionVOList(versions);
    }

    /**
     * 版本回滚（加 fileGroupId 分布式锁包裹事务，防止并发产生双 latest 或重复版本号）
     */
    public FileVersionVO rollbackVersion(Long fileGroupId, Long targetVersionId) {
        checkFilePermission(fileGroupId, PermissionAction.EDIT);
        RedissonClient redisson = redissonProvider.getIfAvailable();
        RLock lock = redisson != null ? redisson.getLock(VERSION_LOCK_PREFIX + fileGroupId) : null;
        boolean locked = false;
        try {
            if (lock != null) {
                locked = lock.tryLock(10, 30, TimeUnit.SECONDS);
                if (!locked) {
                    throw new BusinessException(ResultCode.SYSTEM_ERROR, "文件版本正在变更，请稍后重试");
                }
            }
            return executeInTx(() -> {
                SysFileVersion target = fileVersionMapper.selectById(targetVersionId);
                if (target == null || !fileGroupId.equals(target.getFileGroupId())) {
                    throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "目标版本不存在");
                }
                incrementRefCount(target.getObjectId());
                SysFileVersion newVer = appendNewVersion(
                        fileGroupId, target.getObjectId(), target.getOriginalName(), target.getExt(),
                        "ROLLBACK", "回滚至 v" + target.getVersionNo(), SecurityUtils.getUserId());
                SysFileObject obj = fileObjectMapper.selectById(newVer.getObjectId());
                return toVersionVO(newVer, obj);
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "版本回滚被中断");
        } finally {
            if (lock != null && locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 分页查询目录下的最新文件（兼容 4 参旧签名）
     */
    public Page<FileVersionVO> pageFilesByFolder(Long folderId, String keyword, long current, long size) {
        return pageFilesByFolder(folderId, keyword, null, null, null, current, size);
    }

    /**
     * 分页查询最新文件（支持目录/关键字/来源范围/文件分类/存储驱动多维筛选，严格权限隔离）
     */
    public Page<FileVersionVO> pageFilesByFolder(Long folderId, String keyword, String sourceScope,
                                                 String category, String storageType, long current, long size) {
        LambdaQueryWrapper<SysFileVersion> wrapper = new LambdaQueryWrapper<SysFileVersion>()
                .eq(SysFileVersion::getIsLatest, 1)
                .orderByDesc(SysFileVersion::getUpdateTime)
                .orderByDesc(SysFileVersion::getId);

        if (folderId != null && folderId > 0) {
            // 指定目录：校验该目录的 READ 权限
            filePermissionService.checkFolderPermission(folderId, FilePermissionService.Action.READ);
            wrapper.eq(SysFileVersion::getFolderId, folderId);
        } else if (!filePermissionService.isAdminOrManager()) {
            // 未指定目录且非管理员/文件管理员：仅返回用户有权查看的目录内文件及本人上传的无目录文件
            Long userId = SecurityUtils.getUserId();
            Long deptId = SecurityUtils.getDeptId();
            if (userId == null) {
                throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未登录用户无权查询文件");
            }
            List<Long> readableFolderIds = listReadableFolderIds(userId, deptId);
            wrapper.and(w -> {
                w.isNull(SysFileVersion::getFolderId).eq(SysFileVersion::getCreateBy, userId);
                if (!readableFolderIds.isEmpty()) {
                    w.or().in(SysFileVersion::getFolderId, readableFolderIds);
                }
            });
        }

        // 来源范围筛选：BIZ_ATTACHMENT（业务附件）/ FOLDER（目录资料）/ UNCATEGORIZED（未归类独立文件）
        if (StrUtil.isNotBlank(sourceScope) && !"ALL".equalsIgnoreCase(sourceScope.trim())) {
            String scope = sourceScope.trim().toUpperCase(Locale.ROOT);
            if ("BIZ_ATTACHMENT".equals(scope)) {
                List<Long> attachedGroupIds = bizAttachmentMapper.selectList(
                                new LambdaQueryWrapper<BizAttachment>().select(BizAttachment::getFileGroupId))
                        .stream().map(BizAttachment::getFileGroupId).filter(Objects::nonNull).distinct().toList();
                if (attachedGroupIds.isEmpty()) {
                    return new Page<>(current, size, 0);
                }
                wrapper.in(SysFileVersion::getFileGroupId, attachedGroupIds);
            } else if ("FOLDER".equals(scope)) {
                wrapper.isNotNull(SysFileVersion::getFolderId).gt(SysFileVersion::getFolderId, 0L);
            } else if ("UNCATEGORIZED".equals(scope)) {
                wrapper.isNull(SysFileVersion::getFolderId);
                List<Long> attachedGroupIds = bizAttachmentMapper.selectList(
                                new LambdaQueryWrapper<BizAttachment>().select(BizAttachment::getFileGroupId))
                        .stream().map(BizAttachment::getFileGroupId).filter(Objects::nonNull).distinct().toList();
                if (!attachedGroupIds.isEmpty()) {
                    wrapper.notIn(SysFileVersion::getFileGroupId, attachedGroupIds);
                }
            }
        }

        // 文件分类筛选
        if (StrUtil.isNotBlank(category) && !"ALL".equalsIgnoreCase(category.trim())) {
            String cat = category.trim().toUpperCase(Locale.ROOT);
            List<String> catExts = resolveCategoryExts(cat);
            if ("OTHER".equals(cat)) {
                List<String> allKnown = List.of(
                        "doc", "docx", "rtf", "odt", "pdf",
                        "xls", "xlsx", "csv", "ods", "ppt", "pptx", "odp",
                        "jpg", "jpeg", "png", "gif", "bmp", "webp", "svg",
                        "zip", "rar", "7z", "tar", "gz",
                        "txt", "md", "json", "xml", "log");
                wrapper.notIn(SysFileVersion::getExt, allKnown);
            } else if (!catExts.isEmpty()) {
                wrapper.in(SysFileVersion::getExt, catExts);
            }
        }

        // 存储驱动筛选
        if (StrUtil.isNotBlank(storageType) && !"ALL".equalsIgnoreCase(storageType.trim())) {
            List<Long> matchedObjIds = fileObjectMapper.selectList(
                            new LambdaQueryWrapper<SysFileObject>()
                                    .select(SysFileObject::getId)
                                    .eq(SysFileObject::getStorageType, storageType.trim().toLowerCase(Locale.ROOT)))
                    .stream().map(SysFileObject::getId).filter(Objects::nonNull).toList();
            if (matchedObjIds.isEmpty()) {
                return new Page<>(current, size, 0);
            }
            wrapper.in(SysFileVersion::getObjectId, matchedObjIds);
        }

        // 关键字筛选（同时匹配文件名或上传人姓名/账号）
        if (StrUtil.isNotBlank(keyword)) {
            String kw = keyword.trim();
            List<Long> matchedUserIds = findUserIdsByKeyword(kw);
            if (matchedUserIds.isEmpty()) {
                wrapper.like(SysFileVersion::getOriginalName, kw);
            } else {
                wrapper.and(w -> w.like(SysFileVersion::getOriginalName, kw)
                        .or().in(SysFileVersion::getCreateBy, matchedUserIds));
            }
        }

        Page<SysFileVersion> page = fileVersionMapper.selectPage(new Page<>(current, size), wrapper);
        Page<FileVersionVO> voPage = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        voPage.setRecords(toVersionVOList(page.getRecords()));
        return voPage;
    }

    /**
     * 查询当前用户可见范围内的文件存储概览统计（管理员为全站视角）
     */
    public Map<String, Object> getFileStats() {
        boolean isManager = filePermissionService.isAdminOrManager();
        LambdaQueryWrapper<SysFileVersion> latestWrapper = new LambdaQueryWrapper<SysFileVersion>()
                .eq(SysFileVersion::getIsLatest, 1);
        if (!isManager) {
            Long userId = SecurityUtils.getUserId();
            Long deptId = SecurityUtils.getDeptId();
            if (userId == null) {
                throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未登录用户无权查询统计");
            }
            List<Long> readableFolderIds = listReadableFolderIds(userId, deptId);
            latestWrapper.and(w -> {
                w.isNull(SysFileVersion::getFolderId).eq(SysFileVersion::getCreateBy, userId);
                if (!readableFolderIds.isEmpty()) {
                    w.or().in(SysFileVersion::getFolderId, readableFolderIds);
                }
            });
        }
        List<SysFileVersion> latestFiles = fileVersionMapper.selectList(latestWrapper);
        long totalFiles = latestFiles.size();

        Set<Long> objIds = latestFiles.stream()
                .map(SysFileVersion::getObjectId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, SysFileObject> objMap = objIds.isEmpty()
                ? Collections.emptyMap()
                : fileObjectMapper.selectBatchIds(objIds).stream()
                        .collect(Collectors.toMap(SysFileObject::getId, Function.identity(), (a, b) -> a));

        long totalLogicalSize = 0L;
        long folderFileCount = 0L;
        Map<String, Long> storageCounts = new LinkedHashMap<>();
        for (SysFileVersion v : latestFiles) {
            if (v.getFolderId() != null && v.getFolderId() > 0) {
                folderFileCount++;
            }
            SysFileObject obj = objMap.get(v.getObjectId());
            if (obj != null) {
                if (obj.getFileSize() != null) {
                    totalLogicalSize += obj.getFileSize();
                }
                String st = StrUtil.blankToDefault(obj.getStorageType(), "local");
                storageCounts.merge(st, 1L, Long::sum);
            }
        }
        long totalPhysicalSize = objMap.values().stream()
                .map(SysFileObject::getFileSize)
                .filter(Objects::nonNull)
                .mapToLong(Long::longValue)
                .sum();
        long savedSize = Math.max(0L, totalLogicalSize - totalPhysicalSize);

        Set<Long> visibleGroupIds = latestFiles.stream()
                .map(SysFileVersion::getFileGroupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        long bizAttachmentCount = 0L;
        if (!visibleGroupIds.isEmpty()) {
            bizAttachmentCount = bizAttachmentMapper.selectList(
                            new LambdaQueryWrapper<BizAttachment>()
                                    .select(BizAttachment::getFileGroupId)
                                    .in(BizAttachment::getFileGroupId, visibleGroupIds))
                    .stream().map(BizAttachment::getFileGroupId).filter(Objects::nonNull).distinct().count();
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalFiles", totalFiles);
        result.put("totalLogicalSize", totalLogicalSize);
        result.put("totalPhysicalSize", totalPhysicalSize);
        result.put("savedSize", savedSize);
        result.put("bizAttachmentCount", bizAttachmentCount);
        result.put("folderFileCount", folderFileCount);
        result.put("storageCounts", storageCounts);
        result.put("isManager", isManager);
        return result;
    }

    /**
     * 重命名文件组（仅更新最新版本文件名，自动保留原扩展名并做安全清洗）
     */
    @Transactional(rollbackFor = Exception.class)
    public FileVersionVO renameFileGroup(Long fileGroupId, String newName) {
        checkFilePermission(fileGroupId, PermissionAction.WRITE);
        if (StrUtil.isBlank(newName)) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "新文件名不能为空");
        }
        SysFileVersion latest = resolveVersion(fileGroupId, null);
        String sanitized = securityValidator.sanitizeFileName(newName.trim());
        String origExt = StrUtil.blankToDefault(latest.getExt(), "").trim().toLowerCase(Locale.ROOT);
        if (StrUtil.isNotBlank(origExt) && !sanitized.toLowerCase(Locale.ROOT).endsWith("." + origExt)) {
            sanitized = sanitized + "." + origExt;
        }
        latest.setOriginalName(sanitized);
        fileVersionMapper.updateById(latest);
        List<FileVersionVO> list = toVersionVOList(List.of(latest));
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * 移动文件组至指定目录（targetFolderId 为空或 <= 0 时移回未归类）
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean moveFileGroup(Long fileGroupId, Long targetFolderId) {
        checkFilePermission(fileGroupId, PermissionAction.WRITE);
        Long normalizedFolderId = (targetFolderId != null && targetFolderId > 0) ? targetFolderId : null;
        if (normalizedFolderId != null) {
            filePermissionService.checkFolderPermission(normalizedFolderId, FilePermissionService.Action.WRITE);
        }
        int updated = fileVersionMapper.update(null, new LambdaUpdateWrapper<SysFileVersion>()
                .eq(SysFileVersion::getFileGroupId, fileGroupId)
                .set(SysFileVersion::getFolderId, normalizedFolderId));
        return updated > 0;
    }

    /**
     * 批量逻辑删除文件组（逐项校验权限）
     */
    @Transactional(rollbackFor = Exception.class)
    public int batchDeleteFileGroups(List<Long> fileGroupIds) {
        if (fileGroupIds == null || fileGroupIds.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (Long gid : fileGroupIds.stream().filter(Objects::nonNull).distinct().toList()) {
            if (deleteFileGroup(gid)) {
                count++;
            }
        }
        return count;
    }

    private List<String> resolveCategoryExts(String cat) {
        return switch (cat) {
            case "WORD" -> List.of("doc", "docx", "rtf", "odt");
            case "PDF" -> List.of("pdf");
            case "EXCEL" -> List.of("xls", "xlsx", "csv", "ods");
            case "PPT" -> List.of("ppt", "pptx", "odp");
            case "IMAGE" -> List.of("jpg", "jpeg", "png", "gif", "bmp", "webp", "svg");
            case "ARCHIVE" -> List.of("zip", "rar", "7z", "tar", "gz");
            case "TEXT" -> List.of("txt", "md", "json", "xml", "log");
            default -> List.of();
        };
    }

    private List<Long> findUserIdsByKeyword(String kw) {
        UserService us = userServiceProvider != null ? userServiceProvider.getIfAvailable() : null;
        if (us == null || StrUtil.isBlank(kw)) {
            return List.of();
        }
        try {
            return us.lambdaQuery()
                    .select(SysUser::getId)
                    .and(w -> w.like(SysUser::getNickname, kw).or().like(SysUser::getUsername, kw))
                    .last("LIMIT 50")
                    .list()
                    .stream()
                    .map(SysUser::getId)
                    .filter(Objects::nonNull)
                    .toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<Long> listReadableFolderIds(Long userId, Long deptId) {
        LambdaQueryWrapper<SysFileFolder> fw = new LambdaQueryWrapper<SysFileFolder>()
                .select(SysFileFolder::getId)
                .and(w -> {
                    w.eq(SysFileFolder::getOwnerType, "SYS");
                    if (deptId != null) {
                        w.or(d -> d.eq(SysFileFolder::getOwnerType, "DEPT").eq(SysFileFolder::getOwnerId, deptId));
                    }
                    if (userId != null) {
                        w.or(u -> u.eq(SysFileFolder::getOwnerType, "USER").eq(SysFileFolder::getOwnerId, userId));
                    }
                });
        return folderMapper.selectList(fw).stream().map(SysFileFolder::getId).toList();
    }

    /**
     * 逻辑删除文件组（同步逻辑删除关联业务附件，避免残留脏绑定）
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteFileGroup(Long fileGroupId) {
        checkFilePermission(fileGroupId, PermissionAction.WRITE);
        List<SysFileVersion> versions = fileVersionMapper.selectList(
                new LambdaQueryWrapper<SysFileVersion>().eq(SysFileVersion::getFileGroupId, fileGroupId));
        if (versions.isEmpty()) {
            return false;
        }
        fileVersionMapper.delete(new LambdaQueryWrapper<SysFileVersion>()
                .eq(SysFileVersion::getFileGroupId, fileGroupId));
        bizAttachmentMapper.delete(new LambdaQueryWrapper<BizAttachment>()
                .eq(BizAttachment::getFileGroupId, fileGroupId));
        for (SysFileVersion v : versions) {
            decrementRefCount(v.getObjectId());
        }
        return true;
    }

    public SysFileVersion resolveLatestVersion(Long fileGroupId) {
        return resolveVersion(fileGroupId, null);
    }

    public SysFileObject getObjectById(Long objectId) {
        return fileObjectMapper.selectById(objectId);
    }

    public enum PermissionAction {
        READ, WRITE, EDIT
    }

    /**
     * 委托统一权限服务校验文件组权限
     */
    public void checkFilePermission(Long fileGroupId, PermissionAction action) {
        FilePermissionService.Action target = switch (action) {
            case READ -> FilePermissionService.Action.READ;
            case WRITE -> FilePermissionService.Action.WRITE;
            case EDIT -> FilePermissionService.Action.EDIT;
        };
        filePermissionService.checkFilePermission(fileGroupId, target);
    }

    /**
     * 解析文件版本并强制校验 versionId 归属指定 fileGroupId（防跨组 IDOR 越权下载）
     */
    public SysFileVersion resolveVersion(Long fileGroupId, Long versionId) {
        SysFileVersion version;
        if (versionId != null) {
            version = fileVersionMapper.selectById(versionId);
            if (version != null && !Objects.equals(fileGroupId, version.getFileGroupId())) {
                throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "版本与文件组不匹配，拒绝越权访问");
            }
        } else {
            version = fileVersionMapper.selectOne(new LambdaQueryWrapper<SysFileVersion>()
                    .eq(SysFileVersion::getFileGroupId, fileGroupId)
                    .eq(SysFileVersion::getIsLatest, 1)
                    .last("LIMIT 1"));
        }
        if (version == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "文件不存在: " + fileGroupId);
        }
        return version;
    }

    private SysFileObject findObjectBySha256AndSize(String sha256, long size) {
        return fileObjectMapper.selectOne(new LambdaQueryWrapper<SysFileObject>()
                .eq(SysFileObject::getSha256, sha256)
                .eq(SysFileObject::getFileSize, size)
                .last("LIMIT 1"));
    }

    private SysFileObject persistOrReuseObject(String sha256, long size, String storageType,
                                               String bucket, String objectKey, String mimeType,
                                               StorageProvider provider) {
        SysFileObject obj = new SysFileObject();
        obj.setSha256(sha256);
        obj.setFileSize(size);
        obj.setStorageType(storageType);
        obj.setBucket(bucket);
        obj.setObjectKey(objectKey);
        obj.setMimeType(mimeType);
        obj.setRefCount(1);
        try {
            fileObjectMapper.insert(obj);
            return obj;
        } catch (DuplicateKeyException e) {
            // 并发上传同一内容时删除新建物理副本并复用已有 CAS 记录
            provider.deleteObject(bucket, objectKey);
            SysFileObject existing = findObjectBySha256AndSize(sha256, size);
            if (existing != null) {
                incrementRefCount(existing.getId());
                return existing;
            }
            throw e;
        }
    }

    public void incrementRefCount(Long objectId) {
        fileObjectMapper.update(null, new LambdaUpdateWrapper<SysFileObject>()
                .eq(SysFileObject::getId, objectId)
                .setSql("ref_count = ref_count + 1"));
    }

    public void decrementRefCount(Long objectId) {
        fileObjectMapper.update(null, new LambdaUpdateWrapper<SysFileObject>()
                .eq(SysFileObject::getId, objectId)
                .gt(SysFileObject::getRefCount, 0)
                .setSql("ref_count = ref_count - 1"));
    }

    private SysFileVersion createInitialVersion(Long objectId, String originalName, String ext,
                                                String sourceType, String summary, Long folderId, Long userId) {
        long groupId = IdUtil.getSnowflakeNextId();
        SysFileVersion version = new SysFileVersion();
        version.setFileGroupId(groupId);
        version.setVersionNo(1);
        version.setParentVersionId(null);
        version.setObjectId(objectId);
        version.setOriginalName(originalName);
        version.setExt(ext);
        version.setSourceType(sourceType);
        version.setChangeSummary(summary);
        version.setFolderId(folderId);
        version.setIsLatest(1);
        version.setCreateBy(userId);
        fileVersionMapper.insert(version);
        return version;
    }

    private SysFileVersion appendNewVersion(Long fileGroupId, Long objectId, String originalName, String ext,
                                            String sourceType, String summary, Long userId) {
        SysFileVersion latest = fileVersionMapper.selectOne(new LambdaQueryWrapper<SysFileVersion>()
                .eq(SysFileVersion::getFileGroupId, fileGroupId)
                .eq(SysFileVersion::getIsLatest, 1)
                .last("LIMIT 1"));
        int nextNo = latest != null ? latest.getVersionNo() + 1 : 1;
        Long parentId = latest != null ? latest.getId() : null;
        Long folderId = latest != null ? latest.getFolderId() : null;

        if (latest != null) {
            fileVersionMapper.update(null, new LambdaUpdateWrapper<SysFileVersion>()
                    .eq(SysFileVersion::getFileGroupId, fileGroupId)
                    .eq(SysFileVersion::getIsLatest, 1)
                    .set(SysFileVersion::getIsLatest, 0));
        }

        SysFileVersion next = new SysFileVersion();
        next.setFileGroupId(fileGroupId);
        next.setVersionNo(nextNo);
        next.setParentVersionId(parentId);
        next.setObjectId(objectId);
        next.setOriginalName(originalName);
        next.setExt(ext);
        next.setSourceType(sourceType);
        next.setChangeSummary(summary);
        next.setFolderId(folderId);
        next.setIsLatest(1);
        next.setCreateBy(userId);
        fileVersionMapper.insert(next);
        return next;
    }

    private void bindIfRequested(String bizType, Long bizId, String slotKey, Long fileGroupId, Long userId) {
        if (StrUtil.isBlank(bizType) || bizId == null) {
            return;
        }
        // 二次兜底校验业务单据写权限
        filePermissionService.checkBizPermission(bizType, bizId, FilePermissionService.Action.WRITE);
        String slot = StrUtil.blankToDefault(slotKey, "default");
        Long count = bizAttachmentMapper.selectCount(new LambdaQueryWrapper<BizAttachment>()
                .eq(BizAttachment::getBizType, bizType)
                .eq(BizAttachment::getBizId, bizId)
                .eq(BizAttachment::getSlotKey, slot));
        BizAttachment attachment = new BizAttachment();
        attachment.setBizType(bizType);
        attachment.setBizId(bizId);
        attachment.setSlotKey(slot);
        attachment.setFileGroupId(fileGroupId);
        attachment.setSortOrder(count != null ? count.intValue() : 0);
        attachment.setCreateBy(userId);
        bizAttachmentMapper.insert(attachment);
    }

    /**
     * 校验上传会话处于活跃状态且归属当前登录用户（防止跨用户会话劫持）
     */
    private SysFileChunkSession requireOwnedActiveSession(String uploadId) {
        SysFileChunkSession session = chunkSessionMapper.selectOne(
                new LambdaQueryWrapper<SysFileChunkSession>()
                        .eq(SysFileChunkSession::getUploadId, uploadId));
        if (session == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "上传会话不存在");
        }
        Long currentUserId = SecurityUtils.getUserId();
        if (!filePermissionService.isStrictAdmin()
                && session.getCreateBy() != null
                && !Objects.equals(session.getCreateBy(), currentUserId)) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权操作他人的上传会话");
        }
        if (session.getExpireTime().isBefore(LocalDateTime.now()) || "EXPIRED".equals(session.getStatus())) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "上传会话已过期，请重新初始化");
        }
        if ("COMPLETED".equals(session.getStatus())) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "上传会话已完成");
        }
        return session;
    }

    private long computeExpectedChunkSize(SysFileChunkSession session, int chunkIndex) {
        long chunkSize = session.getChunkSize();
        int totalChunks = session.getTotalChunks();
        if (chunkIndex < totalChunks - 1) {
            return chunkSize;
        }
        return session.getFileSize() - (long) (totalChunks - 1) * chunkSize;
    }

    private Set<String> resolveBizAllowedExtensions(String bizType) {
        if (StrUtil.isBlank(bizType)) {
            return Collections.emptySet();
        }
        Optional<BizAttachmentHandler> handlerOpt = attachmentHandlerRegistry.findByBizType(bizType);
        if (handlerOpt.isPresent()) {
            Set<String> spiExts = handlerOpt.get().getAllowedExtensions();
            if (spiExts != null && !spiExts.isEmpty()) {
                return spiExts;
            }
        }
        return fileStorageProperties != null
                ? fileStorageProperties.getBizAllowedExtensions(bizType)
                : Collections.emptySet();
    }

    private void validateStoredObjectMagic(StorageProvider provider, String bucket, String objectKey, String ext) {
        try (InputStream in = provider.getObjectStream(bucket, objectKey, 0L, 63L)) {
            byte[] header = new byte[64];
            int len = readFullyUpTo(in, header);
            securityValidator.validateMagicNumber(ext, header, len);
        } catch (BusinessException e) {
            throw e;
        } catch (IOException e) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "读取对象头校验魔数失败");
        }
    }

    private boolean acquireUserChunkPermit(Long userId) {
        int limit = fileStorageProperties.getUpload() != null
                ? fileStorageProperties.getUpload().getMaxConcurrentChunksPerUser() : 10;
        if (limit <= 0) {
            return true;
        }
        Long uid = userId != null ? userId : 0L;
        RedissonClient redisson = redissonProvider.getIfAvailable();
        if (redisson != null) {
            try {
                RAtomicLong counter = redisson.getAtomicLong(USER_CHUNK_INFLIGHT_PREFIX + uid);
                long current = counter.incrementAndGet();
                counter.expire(Duration.ofMinutes(5));
                if (current > limit) {
                    counter.decrementAndGet();
                    return false;
                }
                return true;
            } catch (Exception e) {
                log.warn("Redis 并发分片计数异常，降级本地限流: {}", e.getMessage());
            }
        }
        Semaphore sem = localChunkSemaphores.computeIfAbsent(uid, k -> new Semaphore(limit));
        return sem.tryAcquire();
    }

    private void releaseUserChunkPermit(Long userId) {
        int limit = fileStorageProperties.getUpload() != null
                ? fileStorageProperties.getUpload().getMaxConcurrentChunksPerUser() : 10;
        if (limit <= 0) {
            return;
        }
        Long uid = userId != null ? userId : 0L;
        RedissonClient redisson = redissonProvider.getIfAvailable();
        if (redisson != null) {
            try {
                RAtomicLong counter = redisson.getAtomicLong(USER_CHUNK_INFLIGHT_PREFIX + uid);
                if (counter.decrementAndGet() < 0) {
                    counter.set(0);
                }
                return;
            } catch (Exception ignored) {
            }
        }
        Semaphore sem = localChunkSemaphores.get(uid);
        if (sem != null) {
            sem.release();
        }
    }

    private void markChunkUploaded(String uploadId, int chunkIndex, LocalDateTime expireTime) {
        RedissonClient redisson = redissonProvider.getIfAvailable();
        if (redisson != null) {
            try {
                RBitSet bitSet = redisson.getBitSet(CHUNK_BITMAP_PREFIX + uploadId);
                bitSet.set(chunkIndex, true);
                Duration ttl = Duration.between(LocalDateTime.now(), expireTime);
                if (!ttl.isNegative() && !ttl.isZero()) {
                    bitSet.expire(ttl);
                }
            } catch (Exception e) {
                log.warn("写入 Redis 分片位图失败: {}", e.getMessage());
            }
        }
    }

    /**
     * 一次拉取 Redis BitSet 本地扫描，避免 N 次网络往返 RTT
     */
    private List<Integer> queryUploadedChunks(SysFileChunkSession session) {
        RedissonClient redisson = redissonProvider.getIfAvailable();
        if (redisson != null) {
            try {
                RBitSet rBitSet = redisson.getBitSet(CHUNK_BITMAP_PREFIX + session.getUploadId());
                if (rBitSet.isExists()) {
                    BitSet bs = rBitSet.asBitSet();
                    List<Integer> list = new ArrayList<>();
                    int total = session.getTotalChunks();
                    for (int i = bs.nextSetBit(0); i >= 0 && i < total; i = bs.nextSetBit(i + 1)) {
                        list.add(i);
                    }
                    return list;
                }
            } catch (Exception e) {
                log.warn("读取 Redis 分片位图失败，回退存储扫描: {}", e.getMessage());
            }
        }
        StorageProvider provider = storageRouter.getProvider(session.getStorageType());
        return provider.listUploadedChunks(session.getBucket(), session.getTempKey(), session.getTotalChunks());
    }

    private void clearChunkBitmap(String uploadId) {
        RedissonClient redisson = redissonProvider.getIfAvailable();
        if (redisson != null) {
            try {
                redisson.getBitSet(CHUNK_BITMAP_PREFIX + uploadId).delete();
            } catch (Exception ignored) {
            }
        }
    }

    private record StreamAudit(String sha256, long actualSize, byte[] header, int headerLen) {
    }

    private StreamAudit auditStoredObject(StorageProvider provider, String bucket, String objectKey) {
        try (InputStream in = provider.getObjectStream(bucket, objectKey, null, null)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[STREAM_BUFFER_SIZE];
            byte[] header = new byte[64];
            int headLen = 0;
            long total = 0L;
            int len;
            while ((len = in.read(buf)) != -1) {
                if (headLen < header.length) {
                    int copy = Math.min(header.length - headLen, len);
                    System.arraycopy(buf, 0, header, headLen, copy);
                    headLen += copy;
                }
                md.update(buf, 0, len);
                total += len;
            }
            return new StreamAudit(HexFormat.of().formatHex(md.digest()), total, header, headLen);
        } catch (Exception e) {
            throw new BusinessException(ResultCode.UPLOAD_FILE_EXCEPTION, "校验合并文件摘要与大小失败");
        }
    }

    private static int readFullyUpTo(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n == -1) {
                break;
            }
            total += n;
        }
        return total;
    }

    private <T> T executeInTx(Supplier<T> action) {
        PlatformTransactionManager txManager = transactionManagerProvider != null
                ? transactionManagerProvider.getIfAvailable() : null;
        if (txManager != null) {
            return new TransactionTemplate(txManager).execute(status -> action.get());
        }
        return action.get();
    }

    private String deduplicateZipEntryName(String originalName, Set<String> usedNames) {
        String safe = securityValidator.sanitizeFileName(originalName);
        if (usedNames.add(safe)) {
            return safe;
        }
        int dot = safe.lastIndexOf('.');
        String base = dot > 0 ? safe.substring(0, dot) : safe;
        String ext = dot > 0 ? safe.substring(dot) : "";
        int seq = 1;
        while (true) {
            String candidate = base + "(" + seq + ")" + ext;
            if (usedNames.add(candidate)) {
                return candidate;
            }
            seq++;
        }
    }

    private List<FileVersionVO> toVersionVOList(List<SysFileVersion> versions) {
        if (versions == null || versions.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> objIds = versions.stream()
                .map(SysFileVersion::getObjectId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, SysFileObject> objMap = objIds.isEmpty()
                ? Collections.emptyMap()
                : fileObjectMapper.selectBatchIds(objIds).stream()
                        .collect(Collectors.toMap(SysFileObject::getId, Function.identity(), (a, b) -> a));

        // 批量解析上传人中文姓名（消除 N+1）
        Set<Long> creatorIds = versions.stream()
                .map(SysFileVersion::getCreateBy)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> userNameMap = resolveUserNames(creatorIds);

        // 批量解析目录名称
        Set<Long> folderIds = versions.stream()
                .map(SysFileVersion::getFolderId)
                .filter(id -> id != null && id > 0)
                .collect(Collectors.toSet());
        Map<Long, String> folderNameMap = folderIds.isEmpty()
                ? Collections.emptyMap()
                : folderMapper.selectBatchIds(folderIds).stream()
                        .collect(Collectors.toMap(SysFileFolder::getId, SysFileFolder::getFolderName, (a, b) -> a));

        // 批量解析业务附件关联信息
        Set<Long> groupIds = versions.stream()
                .map(SysFileVersion::getFileGroupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, BizAttachment> bizMap = groupIds.isEmpty()
                ? Collections.emptyMap()
                : bizAttachmentMapper.selectList(
                                new LambdaQueryWrapper<BizAttachment>().in(BizAttachment::getFileGroupId, groupIds))
                        .stream()
                        .collect(Collectors.toMap(BizAttachment::getFileGroupId, Function.identity(), (a, b) -> a));

        boolean isManager = filePermissionService.isAdminOrManager();
        Long currentUserId = SecurityUtils.getUserId();

        List<FileVersionVO> list = new ArrayList<>(versions.size());
        for (SysFileVersion v : versions) {
            FileVersionVO vo = toVersionVO(v, objMap.get(v.getObjectId()));
            if (v.getCreateBy() != null) {
                vo.setUploaderName(userNameMap.getOrDefault(v.getCreateBy(), String.valueOf(v.getCreateBy())));
            }
            if (v.getFolderId() != null && v.getFolderId() > 0) {
                vo.setFolderName(folderNameMap.get(v.getFolderId()));
            }
            BizAttachment binding = bizMap.get(v.getFileGroupId());
            if (binding != null) {
                vo.setBizType(binding.getBizType());
                vo.setBizId(binding.getBizId());
                vo.setBizLabel(formatBizSourceLabel(binding.getBizType(), binding.getBizId()));
            } else if ("PRINT".equalsIgnoreCase(v.getSourceType())) {
                vo.setBizLabel("打印导出");
            }
            vo.setCanModify(isManager || (currentUserId != null && currentUserId.equals(v.getCreateBy())));
            list.add(vo);
        }
        return list;
    }

    private Map<Long, String> resolveUserNames(Set<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        UserService us = userServiceProvider != null ? userServiceProvider.getIfAvailable() : null;
        if (us == null) {
            return Collections.emptyMap();
        }
        try {
            List<SysUser> users = us.listByIds(userIds);
            if (users == null || users.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<Long, String> map = new HashMap<>(users.size());
            for (SysUser u : users) {
                if (u != null && u.getId() != null) {
                    String name = StrUtil.isNotBlank(u.getNickname()) ? u.getNickname().trim() : u.getUsername();
                    map.put(u.getId(), name);
                }
            }
            return map;
        } catch (Exception e) {
            log.warn("批量解析文件上传人姓名失败: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    private String formatBizSourceLabel(String bizType, Long bizId) {
        String typeText = switch (StrUtil.blankToDefault(bizType, "").toLowerCase(Locale.ROOT)) {
            case "leave" -> "请假附件";
            case "print" -> "打印文件";
            case "notice" -> "通知附件";
            case "flow" -> "流程附件";
            default -> StrUtil.isNotBlank(bizType) ? "业务(" + bizType + ")" : "业务附件";
        };
        return bizId != null ? typeText + " #" + bizId : typeText;
    }

    public FileVersionVO toVersionVO(SysFileVersion v, SysFileObject obj) {
        return FileVersionVO.builder()
                .versionId(v.getId())
                .fileGroupId(v.getFileGroupId())
                .versionNo(v.getVersionNo())
                .parentVersionId(v.getParentVersionId())
                .objectId(v.getObjectId())
                .originalName(v.getOriginalName())
                .ext(v.getExt())
                .fileSize(obj != null ? obj.getFileSize() : null)
                .mimeType(obj != null ? obj.getMimeType() : null)
                .sha256(obj != null ? obj.getSha256() : null)
                .storageType(obj != null ? obj.getStorageType() : null)
                .sourceType(v.getSourceType())
                .changeSummary(v.getChangeSummary())
                .folderId(v.getFolderId())
                .isLatest(v.getIsLatest())
                .createBy(v.getCreateBy())
                .createTime(v.getCreateTime())
                .downloadUrl("/api/v1/files/" + v.getFileGroupId() + "/download")
                .previewUrl("/api/v1/files/" + v.getFileGroupId() + "/preview")
                .build();
    }

    /**
     * 计数并捕获首部 64 字节的流包装器（用于未知长度流式保存准确获取 file_size 与魔数校验）
     */
    private static final class CountingHeaderInputStream extends FilterInputStream {
        private final byte[] header = new byte[64];
        private int headerLen = 0;
        private long bytesRead = 0L;

        CountingHeaderInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b != -1) {
                if (headerLen < header.length) {
                    header[headerLen++] = (byte) b;
                }
                bytesRead++;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                if (headerLen < header.length) {
                    int copy = Math.min(header.length - headerLen, n);
                    System.arraycopy(b, off, header, headerLen, copy);
                    headerLen += copy;
                }
                bytesRead += n;
            }
            return n;
        }

        long getBytesRead() {
            return bytesRead;
        }

        byte[] getHeader() {
            return header;
        }

        int getHeaderLen() {
            return headerLen;
        }
    }
}
