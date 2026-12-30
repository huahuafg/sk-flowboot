package com.sk.boot.flowengine.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.common.result.Result;
import com.sk.boot.flowengine.model.entity.FlowMessage;
import com.sk.boot.flowengine.service.FlowMessageService;
import com.sk.boot.framework.security.util.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 流程站内消息（消息中心）
 *
 * <p>查询当前用户收到的审批待办通知消息、未读数、批量已读。
 *
 * @author sk
 */
@Tag(name = "流程站内消息")
@RestController
@RequestMapping("/api/v1/flow/message")
@RequiredArgsConstructor
public class FlowMessageController {

    private final FlowMessageService flowMessageService;

    @Operation(summary = "分页查询当前用户的消息列表")
    @GetMapping("/list")
    public Result<Page<FlowMessage>> list(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) Integer readStatus) {
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            return Result.failed("未登录");
        }
        return Result.success(flowMessageService.listByReceiver(userId, current, size, readStatus));
    }

    @Operation(summary = "当前用户未读消息数")
    @GetMapping("/unread-count")
    public Result<Map<String, Long>> unreadCount() {
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            return Result.failed("未登录");
        }
        return Result.success(Map.of("count", flowMessageService.countUnread(userId)));
    }

    @Operation(summary = "批量标记已读")
    @PutMapping("/read")
    public Result<?> markRead(@RequestBody(required = false) List<Long> ids) {
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            return Result.failed("未登录");
        }
        flowMessageService.markRead(ids, userId);
        return Result.success();
    }
}