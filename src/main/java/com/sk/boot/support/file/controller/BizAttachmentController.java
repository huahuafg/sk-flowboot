package com.sk.boot.support.file.controller;

import com.sk.boot.common.result.Result;
import com.sk.boot.support.file.model.dto.BizAttachmentBindDTO;
import com.sk.boot.support.file.model.dto.BizAttachmentSortDTO;
import com.sk.boot.support.file.model.vo.BizAttachmentVO;
import com.sk.boot.support.file.service.BizAttachmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 业务附件编排接口
 *
 * @author sk
 */
@Tag(name = "10-2.业务附件编排")
@RestController
@RequestMapping("/api/v1/attachments")
@RequiredArgsConstructor
public class BizAttachmentController {

    private final BizAttachmentService bizAttachmentService;

    @GetMapping
    @Operation(summary = "查询业务单据附件列表")
    public Result<List<BizAttachmentVO>> list(
            @RequestParam String bizType,
            @RequestParam Long bizId,
            @RequestParam(required = false) String slotKey) {
        return Result.success(bizAttachmentService.listAttachments(bizType, bizId, slotKey));
    }

    @PostMapping("/bind")
    @Operation(summary = "绑定附件到业务槽位")
    public Result<Void> bind(@Valid @RequestBody BizAttachmentBindDTO dto) {
        bizAttachmentService.bind(dto);
        return Result.success();
    }

    @PutMapping("/reorder")
    @Operation(summary = "附件拖拽排序")
    public Result<Void> reorder(@Valid @RequestBody BizAttachmentSortDTO dto) {
        bizAttachmentService.reorder(dto);
        return Result.success();
    }

    @DeleteMapping("/{attachmentId}")
    @Operation(summary = "解绑业务附件")
    public Result<Boolean> unbind(@PathVariable Long attachmentId) {
        return Result.success(bizAttachmentService.unbind(attachmentId));
    }
}
