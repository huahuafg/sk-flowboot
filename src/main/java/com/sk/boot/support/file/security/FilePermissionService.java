package com.sk.boot.support.file.security;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.framework.security.service.PermissionService;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.file.mapper.BizAttachmentMapper;
import com.sk.boot.support.file.mapper.SysFileFolderMapper;
import com.sk.boot.support.file.mapper.SysFileVersionMapper;
import com.sk.boot.support.file.model.entity.BizAttachment;
import com.sk.boot.support.file.model.entity.SysFileFolder;
import com.sk.boot.support.file.model.entity.SysFileVersion;
import com.sk.boot.support.file.spi.BizAttachmentHandler;
import com.sk.boot.support.file.spi.BizAttachmentHandlerRegistry;
import com.sk.boot.system.service.ConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 文件、目录与业务附件统一鉴权服务（Fail-Closed 权限矩阵）
 *
 * <ul>
 *   <li>{@code ROOT} / {@code ADMIN}：全量放行。</li>
 *   <li>业务附件：优先走 {@link BizAttachmentHandler} SPI；删除/编辑/回滚等修改操作默认严格隔离，仅上传人本人与系统/流程管理员可操作；管理员开启 {@code attachment.allow_flow_collaborator_modify} 开关后允许同流程参与人协作修改。</li>
 *   <li>{@code USER} 目录：仅归属人本人可读写删。</li>
 *   <li>{@code DEPT} 目录：仅本部门可读；部门主管、目录/文件创建人或 {@code sys:file:manage} 可写删。</li>
 *   <li>{@code SYS} 目录：全部登录用户可读；仅管理员或 {@code sys:file:manage} 可写删。</li>
 *   <li>无目录独立文件（{@code folder_id == null}）：仅创建人及管理员可读写删。</li>
 * </ul>
 *
 * @author sk
 */
@Service
public class FilePermissionService {

    public static final String PERM_FILE_MANAGE = "sys:file:manage";
    public static final String PERM_FLOW_ADMIN = "flow:instance:admin";
    public static final String CONFIG_KEY_ALLOW_COLLABORATOR_MODIFY = "attachment.allow_flow_collaborator_modify";
    private static final String ROLE_DEPT_MANAGER = "DEPT_MANAGER";

    private final BizAttachmentMapper bizAttachmentMapper;
    private final SysFileVersionMapper fileVersionMapper;
    private final SysFileFolderMapper folderMapper;
    private final BizAttachmentHandlerRegistry attachmentHandlerRegistry;
    private final ObjectProvider<PermissionService> permissionServiceProvider;
    private final ObjectProvider<ConfigService> configServiceProvider;

    @Autowired
    public FilePermissionService(BizAttachmentMapper bizAttachmentMapper,
                                 SysFileVersionMapper fileVersionMapper,
                                 SysFileFolderMapper folderMapper,
                                 BizAttachmentHandlerRegistry attachmentHandlerRegistry,
                                 ObjectProvider<PermissionService> permissionServiceProvider,
                                 ObjectProvider<ConfigService> configServiceProvider) {
        this.bizAttachmentMapper = bizAttachmentMapper;
        this.fileVersionMapper = fileVersionMapper;
        this.folderMapper = folderMapper;
        this.attachmentHandlerRegistry = attachmentHandlerRegistry;
        this.permissionServiceProvider = permissionServiceProvider;
        this.configServiceProvider = configServiceProvider;
    }

    /** 兼容既有单元测试的 5 参构造函数 */
    public FilePermissionService(BizAttachmentMapper bizAttachmentMapper,
                                 SysFileVersionMapper fileVersionMapper,
                                 SysFileFolderMapper folderMapper,
                                 BizAttachmentHandlerRegistry attachmentHandlerRegistry,
                                 ObjectProvider<PermissionService> permissionServiceProvider) {
        this(bizAttachmentMapper, fileVersionMapper, folderMapper, attachmentHandlerRegistry, permissionServiceProvider, null);
    }

    public enum Action {
        READ, WRITE, EDIT
    }

    public boolean isAdminOrManager() {
        if (SecurityUtils.isRoot() || SecurityUtils.isSystemAdmin()) {
            return true;
        }
        PermissionService ps = permissionServiceProvider != null ? permissionServiceProvider.getIfAvailable() : null;
        return ps != null && ps.hasPerm(PERM_FILE_MANAGE);
    }

    /** 系统管理员 / 文件管理员 / 流程管理员均具备附件管理豁免权 */
    public boolean isAttachmentAdmin() {
        if (isAdminOrManager()) {
            return true;
        }
        PermissionService ps = permissionServiceProvider != null ? permissionServiceProvider.getIfAvailable() : null;
        return ps != null && ps.hasPerm(PERM_FLOW_ADMIN);
    }

    /** 读取全局开关：是否允许同流程其他参与人修改/删除他人上传的附件（默认 false 严格隔离） */
    public boolean isFlowCollaboratorModifyAllowed() {
        ConfigService cs = configServiceProvider != null ? configServiceProvider.getIfAvailable() : null;
        if (cs == null) {
            return false;
        }
        return cs.getBooleanConfig(CONFIG_KEY_ALLOW_COLLABORATOR_MODIFY, false);
    }

    /** 判断当前用户是否有权删除/修改指定业务附件（供后端校验与前端按钮显隐共用同一口径） */
    public boolean canModifyAttachment(BizAttachment binding, SysFileVersion latestVersion) {
        if (binding == null) {
            return false;
        }
        if (isAttachmentAdmin()) {
            return true;
        }
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            return false;
        }
        Optional<BizAttachmentHandler> handlerOpt = attachmentHandlerRegistry.findByBizType(binding.getBizType());
        if (handlerOpt.isPresent()) {
            if (!handlerOpt.get().canWrite(binding.getBizId(), userId)) {
                return false;
            }
        }
        Long uploaderId = binding.getCreateBy() != null
                ? binding.getCreateBy()
                : (latestVersion != null ? latestVersion.getCreateBy() : null);
        if (uploaderId != null && userId.equals(uploaderId)) {
            return true;
        }
        return handlerOpt.isPresent() && isFlowCollaboratorModifyAllowed();
    }

    public boolean isStrictAdmin() {
        return SecurityUtils.isRoot() || SecurityUtils.isSystemAdmin();
    }

    public boolean hasFileManagePerm() {
        return isAdminOrManager();
    }

    /**
     * 校验业务单据附件读/写/编辑权限（未注册 SPI 时默认拒绝，避免 Fail-Open）
     */
    public void checkBizPermission(String bizType, Long bizId, Action action) {
        if (isStrictAdmin()) {
            return;
        }
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未登录用户无权访问业务附件");
        }
        Optional<BizAttachmentHandler> handlerOpt = attachmentHandlerRegistry.findByBizType(bizType);
        if (handlerOpt.isPresent()) {
            BizAttachmentHandler handler = handlerOpt.get();
            boolean allowed = switch (action) {
                case READ -> handler.canRead(bizId, userId);
                case WRITE -> handler.canWrite(bizId, userId);
                case EDIT -> handler.canEdit(bizId, userId);
            };
            if (!allowed) {
                throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权限操作该业务单据附件");
            }
            return;
        }
        // 未注册 SPI 时遵循默认拒绝策略：仅具备 sys:file:manage 权限的运维/管理员允许直接操作未注册业务类型
        if (hasFileManagePerm()) {
            return;
        }
        throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED,
                "未授权的业务附件类型(" + bizType + ")，请由业务模块实现 BizAttachmentHandler SPI");
    }

    /**
     * 校验对单条已有业务附件绑定的操作权限：
     * <ul>
     *   <li>READ：满足业务单据读权限即可。</li>
     *   <li>WRITE / EDIT（删除、排序、修改）：默认严格隔离，仅上传人本人或系统/流程管理员可操作；管理员开启协作开关后允许同流程参与人操作。</li>
     * </ul>
     */
    public void checkAttachmentBindingPermission(BizAttachment binding, Action action) {
        if (isAttachmentAdmin()) {
            return;
        }
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未登录用户无权操作附件");
        }
        Optional<BizAttachmentHandler> handlerOpt = attachmentHandlerRegistry.findByBizType(binding.getBizType());
        if (handlerOpt.isPresent()) {
            BizAttachmentHandler handler = handlerOpt.get();
            boolean allowed = switch (action) {
                case READ -> handler.canRead(binding.getBizId(), userId);
                case WRITE -> handler.canWrite(binding.getBizId(), userId);
                case EDIT -> handler.canEdit(binding.getBizId(), userId);
            };
            if (!allowed) {
                throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权限操作该业务附件");
            }
            if (action != Action.READ) {
                Long uploaderId = resolveBindingUploaderId(binding);
                if (uploaderId != null && !userId.equals(uploaderId) && !isFlowCollaboratorModifyAllowed()) {
                    throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "仅附件上传人本人或管理员可删除/修改他人上传的附件");
                }
            }
            return;
        }
        if (hasFileManagePerm() || userId.equals(binding.getCreateBy())) {
            return;
        }
        throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权限操作该业务附件");
    }

    /**
     * 校验文件组权限（优先业务绑定权限，再校验目录归属与创建人）
     */
    public void checkFilePermission(Long fileGroupId, Action action) {
        if (isAttachmentAdmin()) {
            return;
        }
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未登录用户无权访问文件");
        }

        List<BizAttachment> bindings = bizAttachmentMapper.selectList(
                new LambdaQueryWrapper<BizAttachment>().eq(BizAttachment::getFileGroupId, fileGroupId));
        if (!bindings.isEmpty()) {
            boolean bizAllowedButNotOwner = false;
            for (BizAttachment binding : bindings) {
                Optional<BizAttachmentHandler> handlerOpt = attachmentHandlerRegistry.findByBizType(binding.getBizType());
                if (handlerOpt.isPresent()) {
                    BizAttachmentHandler handler = handlerOpt.get();
                    boolean allowed = switch (action) {
                        case READ -> handler.canRead(binding.getBizId(), userId);
                        case WRITE -> handler.canWrite(binding.getBizId(), userId);
                        case EDIT -> handler.canEdit(binding.getBizId(), userId);
                    };
                    if (allowed) {
                        if (action == Action.READ) {
                            return;
                        }
                        Long uploaderId = resolveBindingUploaderId(binding);
                        if (uploaderId == null || userId.equals(uploaderId) || isFlowCollaboratorModifyAllowed()) {
                            return;
                        }
                        bizAllowedButNotOwner = true;
                    }
                } else {
                    // 未注册 SPI 时仅绑定人本人或具备管理权限者放行
                    if (hasFileManagePerm() || userId.equals(binding.getCreateBy())) {
                        return;
                    }
                }
            }
            if (bizAllowedButNotOwner) {
                throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "仅附件上传人本人或管理员可删除/修改他人上传的附件");
            }
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权限访问该业务附件");
        }

        // 非业务附件：校验目录或独立文件创建人
        SysFileVersion latest = fileVersionMapper.selectOne(new LambdaQueryWrapper<SysFileVersion>()
                .eq(SysFileVersion::getFileGroupId, fileGroupId)
                .eq(SysFileVersion::getIsLatest, 1)
                .last("LIMIT 1"));
        if (latest == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "文件不存在: " + fileGroupId);
        }

        if (latest.getFolderId() != null && latest.getFolderId() > 0) {
            SysFileFolder folder = folderMapper.selectById(latest.getFolderId());
            if (folder == null) {
                // 目录已删，降级按文件创建人校验
                if (!userId.equals(latest.getCreateBy()) && !hasFileManagePerm()) {
                    throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权限访问该文件");
                }
                return;
            }
            checkFolderAccess(folder, action, latest.getCreateBy());
            return;
        }

        // folderId == null 独立文件：仅创建人本人或管理员可读写删
        if (!userId.equals(latest.getCreateBy())) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权限访问他人私有文件");
        }
    }

    /**
     * 校验目录读/写权限（创建/重命名/删除/上传到目录/分页列举）
     */
    public void checkFolderPermission(Long folderId, Action action) {
        if (folderId == null || folderId <= 0) {
            return;
        }
        SysFileFolder folder = folderMapper.selectById(folderId);
        if (folder == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "目录不存在");
        }
        checkFolderAccess(folder, action, folder.getCreateBy());
    }

    /**
     * 校验目录实体权限矩阵
     */
    public void checkFolderAccess(SysFileFolder folder, Action action, Long resourceCreateBy) {
        if (isStrictAdmin()) {
            return;
        }
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未登录用户无权访问目录");
        }
        String ownerType = StrUtil.blankToDefault(folder.getOwnerType(), "SYS").toUpperCase();
        switch (ownerType) {
            case "USER" -> {
                if (!userId.equals(folder.getOwnerId())) {
                    throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权限访问他人私人目录");
                }
            }
            case "DEPT" -> {
                Long deptId = SecurityUtils.getDeptId();
                if (deptId == null || !deptId.equals(folder.getOwnerId())) {
                    throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权限访问其他部门目录");
                }
                if (action != Action.READ) {
                    Set<String> roles = SecurityUtils.getRoles();
                    boolean allowed = hasFileManagePerm()
                            || roles.contains(ROLE_DEPT_MANAGER)
                            || userId.equals(folder.getCreateBy())
                            || (resourceCreateBy != null && userId.equals(resourceCreateBy));
                    if (!allowed) {
                        throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "仅部门主管、创建人或文件管理员可修改部门目录文件");
                    }
                }
            }
            case "SYS" -> {
                if (action != Action.READ && !hasFileManagePerm()) {
                    throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "仅文件管理员可修改系统公共目录");
                }
            }
            default -> throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未知目录归属类型");
        }
    }

    /**
     * 校验目标归属目录的创建写权限
     */
    public void checkCreateFolderPermission(String ownerType, Long targetOwnerId) {
        if (isStrictAdmin()) {
            return;
        }
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "未登录用户无权创建目录");
        }
        switch (ownerType.toUpperCase()) {
            case "USER" -> {
                if (!userId.equals(targetOwnerId)) {
                    throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "仅可创建个人目录");
                }
            }
            case "DEPT" -> {
                Long deptId = SecurityUtils.getDeptId();
                if (deptId == null || !deptId.equals(targetOwnerId)) {
                    throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "无权为其他部门创建目录");
                }
                if (!hasFileManagePerm() && !SecurityUtils.getRoles().contains(ROLE_DEPT_MANAGER)) {
                    throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "仅部门主管或文件管理员可创建部门目录");
                }
            }
            case "SYS" -> {
                if (!hasFileManagePerm()) {
                    throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "仅文件管理员可创建系统公共目录");
                }
            }
            default -> throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "不支持的目录归属类型: " + ownerType);
        }
    }

    private Long resolveBindingUploaderId(BizAttachment binding) {
        if (binding == null) {
            return null;
        }
        if (binding.getCreateBy() != null) {
            return binding.getCreateBy();
        }
        if (binding.getFileGroupId() != null) {
            SysFileVersion latest = fileVersionMapper.selectOne(new LambdaQueryWrapper<SysFileVersion>()
                    .eq(SysFileVersion::getFileGroupId, binding.getFileGroupId())
                    .eq(SysFileVersion::getIsLatest, 1)
                    .last("LIMIT 1"));
            if (latest != null) {
                return latest.getCreateBy();
            }
        }
        return null;
    }
}
