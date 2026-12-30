package com.sk.boot.trail.controller;

import com.sk.boot.common.result.Result;
import com.sk.boot.trail.service.AuditOperationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 审计哈希链校验接口（合规入口）
 *
 * @author sk
 */
@Tag(name = "审计存证")
@RestController
@RequestMapping("/api/v1/audit")
@PreAuthorize("@ss.hasAnyPerm('flow:instance:admin', 'sys:log:list')")
@RequiredArgsConstructor
public class AuditController {

    private final AuditOperationService auditOperationService;

    @Operation(summary = "校验某业务审计哈希链完整性")
    @GetMapping("/verify")
    public Result<?> verify(@RequestParam String bizType, @RequestParam String bizId) {
        Integer brokenIndex = auditOperationService.verifyChain(bizType, bizId);
        return Result.success(brokenIndex == null ? "OK" : ("BROKEN@" + brokenIndex));
    }

    @Operation(summary = "查询某业务审计轨迹")
    @GetMapping("/list")
    public Result<?> list(@RequestParam String bizType, @RequestParam String bizId) {
        return Result.success(auditOperationService.listByBiz(bizType, bizId));
    }
}
