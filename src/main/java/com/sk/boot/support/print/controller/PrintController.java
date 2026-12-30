package com.sk.boot.support.print.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.common.result.Result;
import com.sk.boot.support.file.model.vo.FileVersionVO;
import com.sk.boot.support.print.model.dto.PrintExecuteDTO;
import com.sk.boot.support.print.model.dto.PrintTemplateSaveDTO;
import com.sk.boot.support.print.model.entity.SysPrintTemplate;
import com.sk.boot.support.print.service.PrintEngineService;
import com.sk.boot.support.print.service.PrintTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

/**
 * 统一打印与套打接口
 *
 * @author sk
 */
@Tag(name = "11.统一打印套打")
@RestController
@RequestMapping("/api/v1/print")
@RequiredArgsConstructor
public class PrintController {

    private final PrintTemplateService templateService;
    private final PrintEngineService printEngineService;

    @GetMapping("/templates")
    @Operation(summary = "分页查询打印模板")
    @PreAuthorize("@ss.hasPerm('sys:print:template:list')")
    public Result<Page<SysPrintTemplate>> listTemplates(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String bizType,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size) {
        return Result.success(templateService.page(keyword, bizType, current, size));
    }

    @PostMapping("/templates")
    @Operation(summary = "保存/更新打印模板")
    @PreAuthorize("@ss.hasAnyPerm('sys:print:template:create','sys:print:template:update')")
    public Result<SysPrintTemplate> saveTemplate(@Valid @RequestBody PrintTemplateSaveDTO dto) {
        return Result.success(templateService.saveOrUpdate(dto));
    }

    @DeleteMapping("/templates/{id}")
    @Operation(summary = "删除打印模板")
    @PreAuthorize("@ss.hasPerm('sys:print:template:delete')")
    public Result<Boolean> deleteTemplate(@PathVariable Long id) {
        return Result.success(templateService.delete(id));
    }

    @PostMapping("/preview")
    @Operation(summary = "打印预览（输出 PDF / HTML / Excel 流）")
    public void preview(@Valid @RequestBody PrintExecuteDTO dto, HttpServletResponse response) throws IOException {
        printEngineService.preview(dto, response);
    }

    @PostMapping("/archive")
    @Operation(summary = "打印归档（生成文件存入文件中心并绑定业务附件）")
    public Result<FileVersionVO> archive(@Valid @RequestBody PrintExecuteDTO dto) {
        return Result.success(printEngineService.archive(dto));
    }
}
