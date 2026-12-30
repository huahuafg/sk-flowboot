package com.sk.boot.support.file.service;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.config.property.DocOnlineProperties;
import com.sk.boot.config.property.FileStorageProperties;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.file.model.entity.SysFileObject;
import com.sk.boot.support.file.model.entity.SysFileVersion;
import com.sk.boot.support.file.model.vo.FilePreviewVO;
import com.sk.boot.support.file.model.vo.FileVersionVO;
import com.sk.boot.support.file.spi.StorageProvider;
import com.sk.boot.support.file.spi.StorageProviderRouter;
import com.sk.boot.support.message.model.event.DomainMessageEvent;
import com.sk.boot.trail.service.AuditOperationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 在线预览与 DocOnline 协同编辑闭环服务
 *
 * <p>在不改动外部 {@code doconline} 服务的前提下，采用幂等会话编排（区分只读预览文档 ID 与协同编辑文档 ID，
 * 先查存在性再决定创建或复用）并同时提供被动回调与主动同步（{@link #syncFromDocOnline}）双通道回写增量版本、
 * 记录 {@link AuditOperationService} 哈希链审计日志并发布 {@link DomainMessageEvent} 领域消息事件。
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocOnlineService {

    private static final Set<String> DIRECT_PREVIEW_EXTS = Set.of(
            "jpg", "jpeg", "png", "gif", "bmp", "webp", "pdf", "txt", "md", "json", "csv"
    );
    private static final Set<String> CLIENT_OFFICE_PREVIEW_EXTS = Set.of(
            "docx", "xlsx"
    );
    private static final Set<String> OFFICE_EXTS = Set.of(
            "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp"
    );

    private final FileCenterService fileCenterService;
    private final StorageProviderRouter storageRouter;
    private final DocOnlineClient docOnlineClient;
    private final DocOnlineProperties docOnlineProperties;
    private final FileStorageProperties fileStorageProperties;
    private final ObjectProvider<RedissonClient> redissonProvider;
    private final ObjectProvider<AuditOperationService> auditOperationServiceProvider;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 获取只读预览会话（支持对象存储短期预签名直览、应用鉴权流及 DocOnline 幂等只读预览）
     */
    public FilePreviewVO preview(Long fileGroupId) {
        fileCenterService.checkFilePermission(fileGroupId, FileCenterService.PermissionAction.READ);
        SysFileVersion version = fileCenterService.resolveLatestVersion(fileGroupId);
        SysFileObject fileObj = fileCenterService.getObjectById(version.getObjectId());
        String ext = StrUtil.blankToDefault(version.getExt(), "").toLowerCase(Locale.ROOT);
        String watermark = buildWatermarkText();

        if (DIRECT_PREVIEW_EXTS.contains(ext)) {
            // minio / aliyun 等支持短期预签名 GET URL 的存储优先返回 PRESIGNED 直览模式
            if (fileObj != null) {
                StorageProvider provider = storageRouter.getProvider(fileObj.getStorageType());
                int ttl = fileStorageProperties.getUpload() != null
                        ? fileStorageProperties.getUpload().getPresignedUrlExpireSeconds() : 300;
                String presignedUrl = provider.getPresignedGetUrl(fileObj.getBucket(), fileObj.getObjectKey(), ttl);
                if (StrUtil.isNotBlank(presignedUrl)) {
                    return FilePreviewVO.builder()
                            .mode("PRESIGNED")
                            .url(presignedUrl)
                            .fileName(version.getOriginalName())
                            .ext(ext)
                            .mimeType(fileObj.getMimeType())
                            .editable(false)
                            .watermarkText(watermark)
                            .build();
                }
            }
            return FilePreviewVO.builder()
                    .mode("DIRECT_STREAM")
                    .url("/api/v1/files/" + fileGroupId + "/download?inline=true")
                    .fileName(version.getOriginalName())
                    .ext(ext)
                    .mimeType(fileObj != null ? fileObj.getMimeType() : null)
                    .editable(false)
                    .watermarkText(watermark)
                    .build();
        }

        if (OFFICE_EXTS.contains(ext) && docOnlineClient.isEnabled()) {
            try {
                // 按版本号隔离只读预览 ID，避免二次打开冲突或覆盖正在协同编辑的会话
                String previewDocId = buildPreviewDocumentId(fileGroupId, version.getVersionNo());
                String userId = String.valueOf(SecurityUtils.getUserId());

                ensureDocumentUploaded(previewDocId, userId, watermark, version, fileObj, ext, null);
                String previewUrl = docOnlineClient.getPreviewUrl(previewDocId, userId, watermark);

                return FilePreviewVO.builder()
                        .mode("DOCONLINE")
                        .url(previewUrl)
                        .fileName(version.getOriginalName())
                        .ext(ext)
                        .mimeType(fileObj.getMimeType())
                        .documentId(previewDocId)
                        .editable(false)
                        .watermarkText(watermark)
                        .build();
            } catch (Exception ex) {
                // 若外部 DocOnline 暂不可达且格式支持前端内置渲染，自动降级为 CLIENT_OFFICE
                if (!CLIENT_OFFICE_PREVIEW_EXTS.contains(ext)) {
                    throw ex;
                }
                log.warn("[DocOnline] 外部只读预览失败，自动降级为前端内置 Office 渲染: fileGroupId={}, ext={}, err={}",
                        fileGroupId, ext, ex.getMessage());
            }
        }

        // 未启用 DocOnline 时，对 Word(.docx) / Excel(.xlsx) 直接提供鉴权流供前端内置渲染预览
        if (CLIENT_OFFICE_PREVIEW_EXTS.contains(ext)) {
            return FilePreviewVO.builder()
                    .mode("CLIENT_OFFICE")
                    .url("/api/v1/files/" + fileGroupId + "/download?inline=true")
                    .fileName(version.getOriginalName())
                    .ext(ext)
                    .mimeType(fileObj != null ? fileObj.getMimeType() : null)
                    .editable(false)
                    .watermarkText(watermark)
                    .build();
        }

        return FilePreviewVO.builder()
                .mode("UNSUPPORTED")
                .url("/api/v1/files/" + fileGroupId + "/download")
                .fileName(version.getOriginalName())
                .ext(ext)
                .mimeType(fileObj != null ? fileObj.getMimeType() : null)
                .editable(false)
                .watermarkText(watermark)
                .build();
    }

    /**
     * 开启在线协同编辑会话（幂等：先查是否存在，已存在则直接调用 edit 接口复用协作会话）
     */
    public FilePreviewVO edit(Long fileGroupId) {
        fileCenterService.checkFilePermission(fileGroupId, FileCenterService.PermissionAction.EDIT);
        if (!docOnlineClient.isEnabled()) {
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "DocOnline 在线编辑服务未启用");
        }
        SysFileVersion version = fileCenterService.resolveLatestVersion(fileGroupId);
        SysFileObject fileObj = fileCenterService.getObjectById(version.getObjectId());
        String ext = StrUtil.blankToDefault(version.getExt(), "").toLowerCase(Locale.ROOT);
        if (!OFFICE_EXTS.contains(ext)) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "该文件类型不支持在线编辑: ." + ext);
        }

        // 基于当前版本号构建协同编辑 ID：同一版本多用户共享实时协同，同步落库新版本或回滚后自动进入新会话
        String editDocId = buildEditDocumentId(fileGroupId, version.getVersionNo());
        String userId = String.valueOf(SecurityUtils.getUserId());
        String userName = StrUtil.blankToDefault(SecurityUtils.getUsername(), "user");
        String callbackUrl = buildCallbackUrl(fileGroupId, editDocId);

        String editUrl;
        if (docOnlineClient.documentExists(editDocId)) {
            editUrl = docOnlineClient.getEditUrl(editDocId, userId, userName);
        } else {
            editUrl = createOrFallbackUrl(editDocId, userId, userName, version, fileObj, ext, callbackUrl, true);
        }

        return FilePreviewVO.builder()
                .mode("DOCONLINE")
                .url(editUrl)
                .fileName(version.getOriginalName())
                .ext(ext)
                .mimeType(fileObj.getMimeType())
                .documentId(editDocId)
                .editable(true)
                .watermarkText(buildWatermarkText())
                .build();
    }

    /**
     * 主动从 DocOnline 同步最新文档并生成增量版本（编辑弹窗关闭或用户点击同步时触发，不依赖 doconline 主动回调）
     */
    public FileVersionVO syncFromDocOnline(Long fileGroupId, String documentId) {
        fileCenterService.checkFilePermission(fileGroupId, FileCenterService.PermissionAction.EDIT);
        if (!docOnlineClient.isEnabled()) {
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "DocOnline 在线编辑服务未启用");
        }
        SysFileVersion latest = fileCenterService.resolveLatestVersion(fileGroupId);
        String resolvedDocId = resolveAndValidateDocId(fileGroupId, documentId, latest.getVersionNo());
        String editorName = StrUtil.blankToDefault(SecurityUtils.getUsername(), "协同编辑者");
        Long operatorId = SecurityUtils.getUserId();

        return pullAndSaveIncrementalVersion(fileGroupId, resolvedDocId, editorName, operatorId, "doconline_sync");
    }

    /**
     * 处理 DocOnline 保存回调：校验签名 -> 加锁 -> 拉取最新流 -> 内容变化时生成增量版本 + 审计 + 领域事件
     */
    public FileVersionVO handleSaveCallback(Long fileGroupId, String documentId, String apiKey,
                                            String timestamp, String signature, String editorName) {
        String docId = StrUtil.isNotBlank(documentId) ? documentId.trim() : buildLegacyDocumentId(fileGroupId);
        validateDocIdOwnership(fileGroupId, docId);
        if (!docOnlineClient.verifyCallbackSignature(apiKey, timestamp, docId, signature)) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "DocOnline 回调签名校验失败");
        }
        return pullAndSaveIncrementalVersion(fileGroupId, docId, editorName, null, "doconline_callback");
    }

    private FileVersionVO pullAndSaveIncrementalVersion(Long fileGroupId, String docId, String editorName,
                                                        Long operatorId, String auditAction) {
        RedissonClient redisson = redissonProvider.getIfAvailable();
        RLock lock = redisson != null ? redisson.getLock("file:doconline:callback:" + fileGroupId) : null;
        boolean locked = false;
        try {
            if (lock != null) {
                locked = lock.tryLock(10, 60, TimeUnit.SECONDS);
                if (!locked) {
                    throw new BusinessException(ResultCode.SYSTEM_ERROR, "正在同步在线文档版本，请稍后");
                }
            }

            SysFileVersion latest = fileCenterService.resolveLatestVersion(fileGroupId);
            SysFileObject latestObj = fileCenterService.getObjectById(latest.getObjectId());
            final FileCenterService.SaveStreamResult[] holder = new FileCenterService.SaveStreamResult[1];

            docOnlineClient.downloadDocumentStream(docId, in -> {
                holder[0] = fileCenterService.saveFromStreamIfChanged(
                        fileGroupId, in, -1L, latest.getOriginalName(),
                        latestObj != null ? latestObj.getMimeType() : "application/octet-stream",
                        "DOCONLINE_EDIT",
                        "在线协同编辑保存" + (StrUtil.isNotBlank(editorName) ? "（" + editorName + "）" : ""),
                        latest.getFolderId(),
                        operatorId);
            });

            FileCenterService.SaveStreamResult result = holder[0];
            if (result == null) {
                return fileCenterService.toVersionVO(latest, latestObj);
            }
            FileVersionVO versionVO = result.version();
            if (result.changed() && versionVO != null) {
                // 写入 AuditOperation SHA-256 哈希链审计轨迹
                recordFileAudit(fileGroupId, auditAction, docId, versionVO, editorName);
                // 直接发布统一领域消息事件，解除 MessageCenterService 对本类的逆向依赖
                if (latest.getCreateBy() != null) {
                    Map<String, Object> vars = new LinkedHashMap<>();
                    vars.put("fileName", versionVO.getOriginalName());
                    vars.put("versionNo", versionVO.getVersionNo());
                    vars.put("editorName", StrUtil.blankToDefault(editorName, "协同编辑者"));
                    eventPublisher.publishEvent(DomainMessageEvent.builder()
                            .eventCode(DomainMessageEvent.EVENT_FILE_VERSION_UPDATED)
                            .bizType("file")
                            .bizId(String.valueOf(fileGroupId))
                            .receiverIds(List.of(latest.getCreateBy()))
                            .senderId(operatorId)
                            .senderName(StrUtil.blankToDefault(editorName, "协同编辑者"))
                            .fallbackTitle("文档已更新")
                            .fallbackContent("文档「" + versionVO.getOriginalName() + "」已生成新版本 v" + versionVO.getVersionNo())
                            .variables(vars)
                            .build());
                }
            }
            return versionVO;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "文档版本同步被中断");
        } finally {
            if (lock != null && locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private void ensureDocumentUploaded(String docId, String userId, String userName,
                                        SysFileVersion version, SysFileObject fileObj,
                                        String ext, String callbackUrl) {
        if (docOnlineClient.documentExists(docId)) {
            return;
        }
        createOrFallbackUrl(docId, userId, userName, version, fileObj, ext, callbackUrl, false);
    }

    private String createOrFallbackUrl(String docId, String userId, String userName,
                                       SysFileVersion version, SysFileObject fileObj,
                                       String ext, String callbackUrl, boolean editMode) {
        StorageProvider provider = storageRouter.getProvider(fileObj.getStorageType());
        try (InputStream in = provider.getObjectStream(fileObj.getBucket(), fileObj.getObjectKey(), null, null)) {
            return docOnlineClient.createDocument(
                    docId, userId, userName, version.getOriginalName(), ext, callbackUrl,
                    in, fileObj.getFileSize() != null ? fileObj.getFileSize() : -1L);
        } catch (BusinessException e) {
            // 并发场景下若另一请求刚好创建完成（提示“已存在”），自动降级拉取预览/编辑 URL
            if (e.getMessage() != null && e.getMessage().contains("已存在")) {
                return editMode
                        ? docOnlineClient.getEditUrl(docId, userId, userName)
                        : docOnlineClient.getPreviewUrl(docId, userId, userName);
            }
            throw e;
        } catch (Exception e) {
            log.error("同步文档到 DocOnline 失败: docId={}", docId, e);
            throw new BusinessException(ResultCode.SYSTEM_ERROR,
                    editMode ? "开启在线编辑失败" : "创建在线预览会话失败");
        }
    }

    private void recordFileAudit(Long fileGroupId, String action, String docId,
                                 FileVersionVO versionVO, String editorName) {
        AuditOperationService auditService = auditOperationServiceProvider.getIfAvailable();
        if (auditService == null) {
            return;
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("documentId", docId);
            payload.put("versionId", versionVO.getVersionId());
            payload.put("versionNo", versionVO.getVersionNo());
            payload.put("fileName", versionVO.getOriginalName());
            payload.put("fileSize", versionVO.getFileSize());
            payload.put("sha256", versionVO.getSha256());
            payload.put("editorName", StrUtil.blankToDefault(editorName, "system"));
            auditService.record("file", String.valueOf(fileGroupId), action, payload);
        } catch (Exception e) {
            log.warn("写入文件哈希链审计日志失败: fileGroupId={}, err={}", fileGroupId, e.getMessage());
        }
    }

    private String resolveAndValidateDocId(Long fileGroupId, String documentId, Integer versionNo) {
        String docId = StrUtil.isNotBlank(documentId)
                ? documentId.trim()
                : buildEditDocumentId(fileGroupId, versionNo);
        validateDocIdOwnership(fileGroupId, docId);
        return docId;
    }

    private void validateDocIdOwnership(Long fileGroupId, String docId) {
        String prefix = "skboot_" + fileGroupId;
        if (!docId.equals(prefix) && !docId.startsWith(prefix + "_")) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "文档标识与文件组不匹配");
        }
    }

    private String buildWatermarkText() {
        String userName = StrUtil.blankToDefault(SecurityUtils.getUsername(), "user");
        Long userId = SecurityUtils.getUserId();
        return userName + " (UID:" + (userId != null ? userId : 0) + ") " + DateUtil.now();
    }

    public String buildPreviewDocumentId(Long fileGroupId, Integer versionNo) {
        return "skboot_" + fileGroupId + "_v" + (versionNo != null ? versionNo : 1);
    }

    public String buildEditDocumentId(Long fileGroupId, Integer versionNo) {
        return "skboot_" + fileGroupId + "_e" + (versionNo != null ? versionNo : 1);
    }

    private String buildLegacyDocumentId(Long fileGroupId) {
        return "skboot_" + fileGroupId;
    }

    private String buildCallbackUrl(Long fileGroupId, String documentId) {
        String base = docOnlineProperties.getCallbackBaseUrl();
        if (StrUtil.isBlank(base)) {
            return null;
        }
        String clean = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        return clean + "/api/v1/files/doconline/callback?fileGroupId=" + fileGroupId + "&documentId=" + documentId;
    }
}
