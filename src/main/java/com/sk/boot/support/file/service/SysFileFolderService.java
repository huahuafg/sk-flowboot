package com.sk.boot.support.file.service;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.file.mapper.SysFileFolderMapper;
import com.sk.boot.support.file.mapper.SysFileVersionMapper;
import com.sk.boot.support.file.model.dto.FolderSaveDTO;
import com.sk.boot.support.file.model.entity.SysFileFolder;
import com.sk.boot.support.file.model.entity.SysFileVersion;
import com.sk.boot.support.file.model.vo.FileFolderVO;
import com.sk.boot.support.file.security.FilePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 通用文件目录树服务（含严格归属隔离与防跨归属挂接校验）
 *
 * @author sk
 */
@Service
@RequiredArgsConstructor
public class SysFileFolderService {

    private final SysFileFolderMapper folderMapper;
    private final SysFileVersionMapper fileVersionMapper;
    private final FilePermissionService filePermissionService;

    public List<FileFolderVO> listTree(String ownerType, Long ownerId) {
        boolean isAdmin = filePermissionService.isStrictAdmin();
        Long currentUserId = SecurityUtils.getUserId();
        Long currentDeptId = SecurityUtils.getDeptId();

        LambdaQueryWrapper<SysFileFolder> wrapper = new LambdaQueryWrapper<SysFileFolder>()
                .orderByAsc(SysFileFolder::getSortOrder)
                .orderByAsc(SysFileFolder::getId);

        if (StrUtil.isNotBlank(ownerType)) {
            String type = ownerType.trim().toUpperCase(Locale.ROOT);
            wrapper.eq(SysFileFolder::getOwnerType, type);
            switch (type) {
                case "USER" -> {
                    // 非管理员严格锁定为当前登录用户，禁止遍历他人私人目录
                    Long uid = isAdmin && ownerId != null ? ownerId : currentUserId;
                    wrapper.eq(SysFileFolder::getOwnerId, uid != null ? uid : -1L);
                }
                case "DEPT" -> {
                    // 非管理员严格锁定为当前所属部门
                    Long did = isAdmin && ownerId != null ? ownerId : currentDeptId;
                    wrapper.eq(SysFileFolder::getOwnerId, did != null ? did : -1L);
                }
                case "SYS" -> wrapper.eq(SysFileFolder::getOwnerId, 0L);
                default -> throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "不支持的目录类型: " + ownerType);
            }
        } else if (!isAdmin) {
            // 未指定类型时，非管理员仅可见 SYS + 本部门 DEPT + 本人 USER 目录
            wrapper.and(w -> {
                w.eq(SysFileFolder::getOwnerType, "SYS");
                if (currentDeptId != null) {
                    w.or(d -> d.eq(SysFileFolder::getOwnerType, "DEPT").eq(SysFileFolder::getOwnerId, currentDeptId));
                }
                if (currentUserId != null) {
                    w.or(u -> u.eq(SysFileFolder::getOwnerType, "USER").eq(SysFileFolder::getOwnerId, currentUserId));
                }
            });
        }

        List<SysFileFolder> all = folderMapper.selectList(wrapper);
        Map<Long, FileFolderVO> map = new LinkedHashMap<>();
        for (SysFileFolder f : all) {
            FileFolderVO vo = new FileFolderVO();
            vo.setId(f.getId());
            vo.setParentId(f.getParentId());
            vo.setTreePath(f.getTreePath());
            vo.setFolderName(f.getFolderName());
            vo.setOwnerType(f.getOwnerType());
            vo.setOwnerId(f.getOwnerId());
            vo.setSortOrder(f.getSortOrder());
            map.put(f.getId(), vo);
        }
        List<FileFolderVO> roots = new ArrayList<>();
        for (FileFolderVO vo : map.values()) {
            if (vo.getParentId() == null || vo.getParentId() == 0L || !map.containsKey(vo.getParentId())) {
                roots.add(vo);
            } else {
                map.get(vo.getParentId()).getChildren().add(vo);
            }
        }
        return roots;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysFileFolder createFolder(FolderSaveDTO dto) {
        String ownerType = StrUtil.blankToDefault(dto.getOwnerType(), "SYS").trim().toUpperCase(Locale.ROOT);
        if (!Set.of("SYS", "DEPT", "USER").contains(ownerType)) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "不支持的目录归属类型: " + ownerType);
        }

        boolean isAdmin = filePermissionService.isStrictAdmin();
        Long ownerId;
        if ("SYS".equals(ownerType)) {
            ownerId = 0L;
        } else if ("USER".equals(ownerType)) {
            ownerId = (isAdmin && dto.getOwnerId() != null && dto.getOwnerId() > 0)
                    ? dto.getOwnerId() : SecurityUtils.getUserId();
        } else {
            ownerId = (isAdmin && dto.getOwnerId() != null && dto.getOwnerId() > 0)
                    ? dto.getOwnerId() : SecurityUtils.getDeptId();
        }
        if (ownerId == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "无法确定目录归属主体");
        }

        // 校验新建目标归属写权限
        filePermissionService.checkCreateFolderPermission(ownerType, ownerId);

        Long parentId = dto.getParentId() != null ? dto.getParentId() : 0L;
        String treePath = "0";
        if (parentId > 0) {
            SysFileFolder parent = folderMapper.selectById(parentId);
            if (parent == null) {
                throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "父目录不存在");
            }
            // 禁止跨归属类型或跨主体挂接子目录
            if (!ownerType.equalsIgnoreCase(parent.getOwnerType())
                    || !Objects.equals(ownerId, parent.getOwnerId())) {
                throw new BusinessException(ResultCode.ACCESS_UNAUTHORIZED, "禁止跨归属类型/主体创建子目录");
            }
            filePermissionService.checkFolderAccess(parent, FilePermissionService.Action.WRITE, parent.getCreateBy());
            treePath = parent.getTreePath() + "," + parent.getId();
        }

        SysFileFolder folder = new SysFileFolder();
        folder.setParentId(parentId);
        folder.setTreePath(treePath);
        folder.setFolderName(dto.getFolderName().trim());
        folder.setOwnerType(ownerType);
        folder.setOwnerId(ownerId);
        folder.setSortOrder(dto.getSortOrder() != null ? dto.getSortOrder() : 0);
        folder.setCreateBy(SecurityUtils.getUserId());
        folderMapper.insert(folder);
        return folder;
    }

    public boolean renameFolder(Long folderId, String newName) {
        if (StrUtil.isBlank(newName)) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "目录名称不能为空");
        }
        SysFileFolder folder = folderMapper.selectById(folderId);
        if (folder == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "目录不存在");
        }
        filePermissionService.checkFolderAccess(folder, FilePermissionService.Action.WRITE, folder.getCreateBy());
        folder.setFolderName(newName.trim());
        return folderMapper.updateById(folder) > 0;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean deleteFolder(Long folderId) {
        SysFileFolder folder = folderMapper.selectById(folderId);
        if (folder == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "目录不存在");
        }
        filePermissionService.checkFolderAccess(folder, FilePermissionService.Action.WRITE, folder.getCreateBy());

        Long childCount = folderMapper.selectCount(
                new LambdaQueryWrapper<SysFileFolder>().eq(SysFileFolder::getParentId, folderId));
        if (childCount != null && childCount > 0) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "请先删除子目录");
        }
        Long fileCount = fileVersionMapper.selectCount(new LambdaQueryWrapper<SysFileVersion>()
                .eq(SysFileVersion::getFolderId, folderId)
                .eq(SysFileVersion::getIsLatest, 1));
        if (fileCount != null && fileCount > 0) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "目录下存在文件，无法删除");
        }
        return folderMapper.deleteById(folderId) > 0;
    }
}
