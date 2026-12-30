package com.sk.boot.support.file.controller;

import com.sk.boot.common.result.Result;
import com.sk.boot.support.file.model.dto.FolderSaveDTO;
import com.sk.boot.support.file.model.entity.SysFileFolder;
import com.sk.boot.support.file.model.vo.FileFolderVO;
import com.sk.boot.support.file.service.SysFileFolderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 通用文件目录树接口
 *
 * @author sk
 */
@Tag(name = "10-3.文件目录编排")
@RestController
@RequestMapping("/api/v1/file-folders")
@RequiredArgsConstructor
public class SysFileFolderController {

    private final SysFileFolderService folderService;

    @GetMapping("/tree")
    @Operation(summary = "获取目录树")
    public Result<List<FileFolderVO>> tree(
            @RequestParam(required = false) String ownerType,
            @RequestParam(required = false) Long ownerId) {
        return Result.success(folderService.listTree(ownerType, ownerId));
    }

    @PostMapping
    @Operation(summary = "新建目录")
    public Result<SysFileFolder> create(@Valid @RequestBody FolderSaveDTO dto) {
        return Result.success(folderService.createFolder(dto));
    }

    @PutMapping("/{folderId}/rename")
    @Operation(summary = "重命名目录")
    public Result<Boolean> rename(@PathVariable Long folderId, @RequestParam String folderName) {
        return Result.success(folderService.renameFolder(folderId, folderName));
    }

    @DeleteMapping("/{folderId}")
    @Operation(summary = "删除空目录")
    public Result<Boolean> delete(@PathVariable Long folderId) {
        return Result.success(folderService.deleteFolder(folderId));
    }
}
