package com.sk.boot.support.file.service;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.file.mapper.BizAttachmentMapper;
import com.sk.boot.support.file.mapper.SysFileObjectMapper;
import com.sk.boot.support.file.mapper.SysFileVersionMapper;
import com.sk.boot.support.file.model.dto.BizAttachmentBindDTO;
import com.sk.boot.support.file.model.dto.BizAttachmentSortDTO;
import com.sk.boot.support.file.model.entity.BizAttachment;
import com.sk.boot.support.file.model.entity.SysFileObject;
import com.sk.boot.support.file.model.entity.SysFileVersion;
import com.sk.boot.support.file.model.vo.BizAttachmentVO;
import com.sk.boot.support.file.security.FilePermissionService;
import com.sk.boot.support.file.spi.BizAttachmentHandlerRegistry;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.UserService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 业务附件编排服务
 *
 * <p>负责业务单据槽位（{@code biz_type + biz_id + slot_key}）绑定、排序、查询与解绑，
 * 通过 {@link FilePermissionService} 严格校验目标业务单据权限及待绑定文件的来源读权限（防借壳提权），
 * 并采用批量查询消除 N+1 性能问题。
 *
 * @author sk
 */
@Service
public class BizAttachmentService {

    private final BizAttachmentMapper bizAttachmentMapper;
    private final SysFileVersionMapper fileVersionMapper;
    private final SysFileObjectMapper fileObjectMapper;
    private final BizAttachmentHandlerRegistry handlerRegistry;
    private final FilePermissionService filePermissionService;
    private final ObjectProvider<UserService> userServiceProvider;

    @Autowired
    public BizAttachmentService(BizAttachmentMapper bizAttachmentMapper,
                                SysFileVersionMapper fileVersionMapper,
                                SysFileObjectMapper fileObjectMapper,
                                BizAttachmentHandlerRegistry handlerRegistry,
                                FilePermissionService filePermissionService,
                                ObjectProvider<UserService> userServiceProvider) {
        this.bizAttachmentMapper = bizAttachmentMapper;
        this.fileVersionMapper = fileVersionMapper;
        this.fileObjectMapper = fileObjectMapper;
        this.handlerRegistry = handlerRegistry;
        this.filePermissionService = filePermissionService;
        this.userServiceProvider = userServiceProvider;
    }

    /** 兼容既有单元测试的 5 参构造函数 */
    public BizAttachmentService(BizAttachmentMapper bizAttachmentMapper,
                                SysFileVersionMapper fileVersionMapper,
                                SysFileObjectMapper fileObjectMapper,
                                BizAttachmentHandlerRegistry handlerRegistry,
                                FilePermissionService filePermissionService) {
        this(bizAttachmentMapper, fileVersionMapper, fileObjectMapper, handlerRegistry, filePermissionService, null);
    }

    public List<BizAttachmentVO> listAttachments(String bizType, Long bizId, String slotKey) {
        boolean hasSpi = handlerRegistry.findByBizType(bizType).isPresent();
        if (hasSpi || filePermissionService.isAdminOrManager()) {
            filePermissionService.checkBizPermission(bizType, bizId, FilePermissionService.Action.READ);
        }

        LambdaQueryWrapper<BizAttachment> wrapper = new LambdaQueryWrapper<BizAttachment>()
                .eq(BizAttachment::getBizType, bizType)
                .eq(BizAttachment::getBizId, bizId)
                .orderByAsc(BizAttachment::getSortOrder)
                .orderByAsc(BizAttachment::getId);
        if (StrUtil.isNotBlank(slotKey)) {
            wrapper.eq(BizAttachment::getSlotKey, slotKey);
        }
        // 未注册 SPI 且非管理员时，仅允许查看本人绑定的记录，杜绝 IDOR 遍历
        if (!hasSpi && !filePermissionService.isAdminOrManager()) {
            Long userId = SecurityUtils.getUserId();
            if (userId == null) {
                throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未登录用户无权查询附件");
            }
            wrapper.eq(BizAttachment::getCreateBy, userId);
        }

        List<BizAttachment> list = bizAttachmentMapper.selectList(wrapper);
        if (list.isEmpty()) {
            return Collections.emptyList();
        }

        // 批量装配版本与物理对象（消除 N+1 查询）
        Set<Long> groupIds = list.stream()
                .map(BizAttachment::getFileGroupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (groupIds.isEmpty()) {
            return Collections.emptyList();
        }

        List<SysFileVersion> latestVersions = fileVersionMapper.selectList(
                new LambdaQueryWrapper<SysFileVersion>()
                        .in(SysFileVersion::getFileGroupId, groupIds)
                        .eq(SysFileVersion::getIsLatest, 1));
        Map<Long, SysFileVersion> versionMap = latestVersions.stream()
                .collect(Collectors.toMap(SysFileVersion::getFileGroupId, Function.identity(), (a, b) -> a));

        Set<Long> objectIds = latestVersions.stream()
                .map(SysFileVersion::getObjectId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, SysFileObject> objectMap = objectIds.isEmpty()
                ? Collections.emptyMap()
                : fileObjectMapper.selectBatchIds(objectIds).stream()
                        .collect(Collectors.toMap(SysFileObject::getId, Function.identity(), (a, b) -> a));

        // 批量解析上传人中文姓名/昵称（消除 N+1 查询）
        Set<Long> uploaderIds = new HashSet<>();
        for (BizAttachment item : list) {
            SysFileVersion ver = versionMap.get(item.getFileGroupId());
            Long uid = item.getCreateBy() != null ? item.getCreateBy() : (ver != null ? ver.getCreateBy() : null);
            if (uid != null) {
                uploaderIds.add(uid);
            }
        }
        Map<Long, String> uploaderNameMap = new HashMap<>();
        UserService userService = userServiceProvider != null ? userServiceProvider.getIfAvailable() : null;
        if (userService != null && !uploaderIds.isEmpty()) {
            List<SysUser> users = userService.listByIds(uploaderIds);
            if (users != null) {
                for (SysUser u : users) {
                    if (u != null && u.getId() != null) {
                        uploaderNameMap.put(u.getId(), StrUtil.blankToDefault(u.getNickname(), u.getUsername()));
                    }
                }
            }
        }

        List<BizAttachmentVO> result = new ArrayList<>(list.size());
        for (BizAttachment item : list) {
            SysFileVersion ver = versionMap.get(item.getFileGroupId());
            if (ver == null) {
                continue;
            }
            SysFileObject obj = objectMap.get(ver.getObjectId());
            Long uploaderId = item.getCreateBy() != null ? item.getCreateBy() : ver.getCreateBy();
            String uploaderName = uploaderId != null
                    ? uploaderNameMap.getOrDefault(uploaderId, String.valueOf(uploaderId))
                    : "-";
            boolean canModify = filePermissionService.canModifyAttachment(item, ver);
            result.add(BizAttachmentVO.builder()
                    .attachmentId(item.getId())
                    .bizType(item.getBizType())
                    .bizId(item.getBizId())
                    .slotKey(item.getSlotKey())
                    .fileGroupId(item.getFileGroupId())
                    .sortOrder(item.getSortOrder())
                    .originalName(ver.getOriginalName())
                    .ext(ver.getExt())
                    .fileSize(obj != null ? obj.getFileSize() : null)
                    .mimeType(obj != null ? obj.getMimeType() : null)
                    .versionNo(ver.getVersionNo())
                    .sourceType(ver.getSourceType())
                    .storageType(obj != null ? obj.getStorageType() : null)
                    .downloadUrl("/api/v1/files/" + item.getFileGroupId() + "/download")
                    .previewUrl("/api/v1/files/" + item.getFileGroupId() + "/preview")
                    .createBy(uploaderId)
                    .uploaderName(uploaderName)
                    .canModify(canModify)
                    .createTime(item.getCreateTime())
                    .build());
        }
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public void bind(BizAttachmentBindDTO dto) {
        filePermissionService.checkBizPermission(dto.getBizType(), dto.getBizId(), FilePermissionService.Action.WRITE);

        // 防借壳提权：强制校验当前用户对每一个待绑定 fileGroupId 均具备 READ 权限
        for (Long groupId : dto.getFileGroupIds()) {
            filePermissionService.checkFilePermission(groupId, FilePermissionService.Action.READ);
        }

        String slot = StrUtil.blankToDefault(dto.getSlotKey(), "default");
        Long existingCount = bizAttachmentMapper.selectCount(new LambdaQueryWrapper<BizAttachment>()
                .eq(BizAttachment::getBizType, dto.getBizType())
                .eq(BizAttachment::getBizId, dto.getBizId())
                .eq(BizAttachment::getSlotKey, slot));
        int order = existingCount != null ? existingCount.intValue() : 0;
        Long userId = SecurityUtils.getUserId();

        for (Long groupId : dto.getFileGroupIds()) {
            Long dup = bizAttachmentMapper.selectCount(new LambdaQueryWrapper<BizAttachment>()
                    .eq(BizAttachment::getBizType, dto.getBizType())
                    .eq(BizAttachment::getBizId, dto.getBizId())
                    .eq(BizAttachment::getSlotKey, slot)
                    .eq(BizAttachment::getFileGroupId, groupId));
            if (dup != null && dup > 0) {
                continue;
            }
            BizAttachment entity = new BizAttachment();
            entity.setBizType(dto.getBizType());
            entity.setBizId(dto.getBizId());
            entity.setSlotKey(slot);
            entity.setFileGroupId(groupId);
            entity.setSortOrder(order++);
            entity.setCreateBy(userId);
            bizAttachmentMapper.insert(entity);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void reorder(BizAttachmentSortDTO dto) {
        List<BizAttachment> targets = bizAttachmentMapper.selectBatchIds(dto.getAttachmentIds());
        if (targets.size() != dto.getAttachmentIds().size()) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "待排序附件不存在");
        }
        for (BizAttachment att : targets) {
            if (!dto.getBizType().equals(att.getBizType()) || !dto.getBizId().equals(att.getBizId())) {
                throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "禁止跨业务单据排序附件");
            }
            filePermissionService.checkAttachmentBindingPermission(att, FilePermissionService.Action.WRITE);
        }

        List<Long> ids = dto.getAttachmentIds();
        for (int i = 0; i < ids.size(); i++) {
            bizAttachmentMapper.update(null, new LambdaUpdateWrapper<BizAttachment>()
                    .eq(BizAttachment::getId, ids.get(i))
                    .eq(BizAttachment::getBizType, dto.getBizType())
                    .eq(BizAttachment::getBizId, dto.getBizId())
                    .set(BizAttachment::getSortOrder, i));
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean unbind(Long attachmentId) {
        BizAttachment entity = bizAttachmentMapper.selectById(attachmentId);
        if (entity == null) {
            return false;
        }
        filePermissionService.checkAttachmentBindingPermission(entity, FilePermissionService.Action.WRITE);
        return bizAttachmentMapper.deleteById(attachmentId) > 0;
    }
}
