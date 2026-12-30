package com.sk.boot.support.file.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.common.annotation.Log;
import com.sk.boot.common.enums.ActionTypeEnum;
import com.sk.boot.common.enums.LogModuleEnum;
import com.sk.boot.common.result.Result;
import com.sk.boot.support.file.model.dto.BatchDownloadDTO;
import com.sk.boot.support.file.model.dto.FileUploadCompleteDTO;
import com.sk.boot.support.file.model.dto.FileUploadInitDTO;
import com.sk.boot.support.file.model.vo.FilePreviewVO;
import com.sk.boot.support.file.model.vo.FileUploadInitVO;
import com.sk.boot.support.file.model.vo.FileVersionVO;
import com.sk.boot.support.file.service.DocOnlineService;
import com.sk.boot.support.file.service.FileCenterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 通用文件中心接口（分片/秒传/断点续传/预签名直传/Range下载/流式ZIP/版本链/DocOnline在线预览编辑与主动同步）
 *
 * @author sk
 */
@Tag(name = "10-1.通用文件中心")
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileCenterController {

    private final FileCenterService fileCenterService;
    private final DocOnlineService docOnlineService;

    @PostMapping("/init")
    @Operation(summary = "上传预检（秒传与断点续传查询）")
    public Result<FileUploadInitVO> initUpload(@Valid @RequestBody FileUploadInitDTO dto) {
        return Result.success(fileCenterService.initUpload(dto));
    }

    @GetMapping("/{uploadId}/chunk-url")
    @Operation(summary = "按需获取分片预签名直传 PUT URL")
    public Result<Map<String, String>> getPresignedChunkUrl(
            @PathVariable String uploadId,
            @RequestParam("chunkIndex") int chunkIndex) {
        String url = fileCenterService.getPresignedChunkPutUrl(uploadId, chunkIndex);
        return Result.success(Map.of("url", url));
    }

    @PostMapping("/chunk")
    @Operation(summary = "上传分片")
    public Result<Void> uploadChunk(
            @RequestParam("uploadId") String uploadId,
            @RequestParam("chunkIndex") int chunkIndex,
            @RequestPart("file") MultipartFile file) {
        fileCenterService.uploadChunk(uploadId, chunkIndex, file);
        return Result.success();
    }

    @PostMapping("/complete")
    @Operation(summary = "合并分片并落库")
    public Result<FileVersionVO> completeUpload(@Valid @RequestBody FileUploadCompleteDTO dto) {
        return Result.success(fileCenterService.completeUpload(dto));
    }

    @PostMapping("/direct")
    @Operation(summary = "小文件流式直传（带CAS去重与魔数校验）")
    public Result<FileVersionVO> uploadDirect(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "folderId", required = false) Long folderId,
            @RequestParam(value = "bizType", required = false) String bizType,
            @RequestParam(value = "bizId", required = false) Long bizId,
            @RequestParam(value = "slotKey", required = false) String slotKey) {
        return Result.success(fileCenterService.uploadDirect(file, folderId, bizType, bizId, slotKey));
    }

    @GetMapping("/{fileGroupId}/download")
    @Operation(summary = "鉴权下载（支持 Range 断点续传）")
    public void download(
            @PathVariable Long fileGroupId,
            @RequestParam(value = "versionId", required = false) Long versionId,
            @RequestParam(value = "inline", defaultValue = "false") boolean inline,
            @RequestHeader(value = "Range", required = false) String rangeHeader,
            HttpServletResponse response) throws IOException {
        fileCenterService.downloadFile(fileGroupId, versionId, inline, rangeHeader, response);
    }

    @PostMapping("/batch-download")
    @Operation(summary = "流式批量打包 ZIP 下载")
    public void batchDownload(@RequestBody BatchDownloadDTO dto, HttpServletResponse response) throws IOException {
        fileCenterService.batchDownloadZip(dto, response);
    }

    @GetMapping("/{fileGroupId}/preview")
    @Operation(summary = "只读在线预览（图片/PDF/预签名/DocOnline）")
    public Result<FilePreviewVO> preview(@PathVariable Long fileGroupId) {
        return Result.success(docOnlineService.preview(fileGroupId));
    }

    @PostMapping("/{fileGroupId}/edit")
    @Operation(summary = "开启 DocOnline 在线协同编辑")
    @Log(module = LogModuleEnum.OTHER, value = ActionTypeEnum.UPDATE, title = "开启在线文档编辑")
    public Result<FilePreviewVO> edit(@PathVariable Long fileGroupId) {
        return Result.success(docOnlineService.edit(fileGroupId));
    }

    @PostMapping("/{fileGroupId}/doconline/sync")
    @Operation(summary = "主动从 DocOnline 同步最新文档并生成增量版本")
    @Log(module = LogModuleEnum.OTHER, value = ActionTypeEnum.UPDATE, title = "主动同步在线编辑文档")
    public Result<FileVersionVO> syncDocOnline(
            @PathVariable Long fileGroupId,
            @RequestParam(value = "documentId", required = false) String documentId) {
        return Result.success(docOnlineService.syncFromDocOnline(fileGroupId, documentId));
    }

    @PostMapping("/doconline/callback")
    @Operation(summary = "DocOnline 保存回调（生成增量版本）")
    @Log(module = LogModuleEnum.OTHER, value = ActionTypeEnum.UPDATE, title = "文档在线编辑保存回调")
    public Result<FileVersionVO> docOnlineCallback(
            @RequestParam("fileGroupId") Long fileGroupId,
            @RequestParam(value = "documentId", required = false) String documentId,
            @RequestHeader(value = "X-API-Key", required = false) String apiKey,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestParam(value = "editorName", required = false) String editorName) {
        return Result.success(docOnlineService.handleSaveCallback(
                fileGroupId, documentId, apiKey, timestamp, signature, editorName));
    }

    @GetMapping("/{fileGroupId}/versions")
    @Operation(summary = "查询文件历史版本列表")
    public Result<List<FileVersionVO>> listVersions(@PathVariable Long fileGroupId) {
        return Result.success(fileCenterService.listVersions(fileGroupId));
    }

    @PostMapping("/{fileGroupId}/rollback/{versionId}")
    @Operation(summary = "回滚至指定历史版本")
    @Log(module = LogModuleEnum.OTHER, value = ActionTypeEnum.UPDATE, title = "文件版本回滚")
    public Result<FileVersionVO> rollback(@PathVariable Long fileGroupId, @PathVariable Long versionId) {
        return Result.success(fileCenterService.rollbackVersion(fileGroupId, versionId));
    }

    @GetMapping("/folder")
    @Operation(summary = "分页查询文件（支持目录/关键字/来源/分类/存储驱动筛选）")
    public Result<Page<FileVersionVO>> pageByFolder(
            @RequestParam(value = "folderId", required = false) Long folderId,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "sourceScope", required = false) String sourceScope,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "storageType", required = false) String storageType,
            @RequestParam(value = "current", defaultValue = "1") long current,
            @RequestParam(value = "size", defaultValue = "20") long size) {
        return Result.success(fileCenterService.pageFilesByFolder(
                folderId, keyword, sourceScope, category, storageType, current, size));
    }

    @GetMapping("/stats")
    @Operation(summary = "查询文件管理存储概览统计")
    public Result<Map<String, Object>> stats() {
        return Result.success(fileCenterService.getFileStats());
    }

    @PutMapping("/group/{fileGroupId}/rename")
    @Operation(summary = "重命名文件")
    @Log(module = LogModuleEnum.OTHER, value = ActionTypeEnum.UPDATE, title = "重命名文件")
    public Result<FileVersionVO> renameGroup(
            @PathVariable Long fileGroupId,
            @RequestParam("name") String name) {
        return Result.success(fileCenterService.renameFileGroup(fileGroupId, name));
    }

    @PutMapping("/group/{fileGroupId}/move")
    @Operation(summary = "移动文件至目标目录（folderId 为空时移至未归类根目录）")
    @Log(module = LogModuleEnum.OTHER, value = ActionTypeEnum.UPDATE, title = "移动文件目录")
    public Result<Boolean> moveGroup(
            @PathVariable Long fileGroupId,
            @RequestParam(value = "folderId", required = false) Long folderId) {
        return Result.success(fileCenterService.moveFileGroup(fileGroupId, folderId));
    }

    @PostMapping("/batch-delete")
    @Operation(summary = "批量逻辑删除文件组")
    @Log(module = LogModuleEnum.OTHER, value = ActionTypeEnum.DELETE, title = "批量删除文件")
    public Result<Integer> batchDelete(@RequestBody List<Long> fileGroupIds) {
        return Result.success(fileCenterService.batchDeleteFileGroups(fileGroupIds));
    }

    @DeleteMapping("/group/{fileGroupId}")
    @Operation(summary = "逻辑删除文件组")
    public Result<Boolean> deleteGroup(@PathVariable Long fileGroupId) {
        return Result.success(fileCenterService.deleteFileGroup(fileGroupId));
    }
}
