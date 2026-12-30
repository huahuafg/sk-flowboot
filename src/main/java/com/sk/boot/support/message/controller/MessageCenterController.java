package com.sk.boot.support.message.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.common.result.Result;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.message.model.dto.MessageTemplateSaveDTO;
import com.sk.boot.support.message.model.entity.SysMessage;
import com.sk.boot.support.message.model.entity.SysMessageDelivery;
import com.sk.boot.support.message.model.entity.SysMessageTemplate;
import com.sk.boot.support.message.service.MessageCenterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 统一消息中心接口（个人收件箱开放给登录用户，模板与投递运维强制按钮权限控制）
 *
 * @author sk
 */
@Tag(name = "12.统一消息中心")
@RestController
@RequestMapping("/api/v1/messages")
@RequiredArgsConstructor
public class MessageCenterController {

    private final MessageCenterService messageCenterService;

    @GetMapping
    @Operation(summary = "分页查询我的站内消息")
    public Result<Page<SysMessage>> list(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) Integer isRead) {
        return Result.success(messageCenterService.pageMyMessages(SecurityUtils.getUserId(), isRead, current, size));
    }

    @GetMapping("/unread-count")
    @Operation(summary = "获取未读消息数量")
    public Result<Map<String, Long>> unreadCount() {
        return Result.success(Map.of("count", messageCenterService.countUnread(SecurityUtils.getUserId())));
    }

    @PutMapping("/read")
    @Operation(summary = "批量标记已读")
    public Result<Boolean> markRead(@RequestBody List<Long> ids) {
        return Result.success(messageCenterService.markRead(ids, SecurityUtils.getUserId()));
    }

    @PutMapping("/read-all")
    @Operation(summary = "全部标记已读")
    public Result<Boolean> markAllRead() {
        return Result.success(messageCenterService.markAllRead(SecurityUtils.getUserId()));
    }

    @GetMapping("/templates")
    @Operation(summary = "查询消息模板列表")
    @PreAuthorize("@ss.hasPerm('sys:message:template:list')")
    public Result<List<SysMessageTemplate>> listTemplates() {
        return Result.success(messageCenterService.listTemplates());
    }

    @PostMapping("/templates")
    @Operation(summary = "保存/更新消息模板")
    @PreAuthorize("@ss.hasAnyPerm('sys:message:template:create','sys:message:template:update')")
    public Result<SysMessageTemplate> saveTemplate(@Valid @RequestBody MessageTemplateSaveDTO dto) {
        return Result.success(messageCenterService.saveTemplate(dto));
    }

    @DeleteMapping("/templates/{id}")
    @Operation(summary = "删除消息模板")
    @PreAuthorize("@ss.hasPerm('sys:message:template:delete')")
    public Result<Boolean> deleteTemplate(@PathVariable Long id) {
        return Result.success(messageCenterService.deleteTemplate(id));
    }

    @GetMapping("/deliveries")
    @Operation(summary = "分页查询多渠道投递记录")
    @PreAuthorize("@ss.hasPerm('sys:message:delivery:list')")
    public Result<Page<SysMessageDelivery>> listDeliveries(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size) {
        return Result.success(messageCenterService.pageDeliveries(status, current, size));
    }

    @PostMapping("/deliveries/{deliveryId}/retry")
    @Operation(summary = "手动补偿重发失败消息")
    @PreAuthorize("@ss.hasPerm('sys:message:delivery:retry')")
    public Result<Boolean> retry(@PathVariable Long deliveryId) {
        return Result.success(messageCenterService.retryDelivery(deliveryId));
    }
}
