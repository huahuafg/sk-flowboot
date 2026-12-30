package com.sk.boot.system.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.common.result.Result;
import com.sk.boot.flowengine.service.CarbonCopyService;
import com.sk.boot.flowengine.service.FlowEngineService;
import com.sk.boot.framework.security.service.PermissionService;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.message.model.entity.SysMessage;
import com.sk.boot.support.message.service.MessageCenterService;
import com.sk.boot.system.model.entity.SysLog;
import com.sk.boot.system.service.LogService;
import com.sk.boot.system.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 工作台首页真实聚合数据接口
 *
 * <p>面向所有已登录用户提供当前用户的真实待办事项、待办概览统计、系统指标及最近动态，
 * 彻底替代前端静态假数据。
 *
 * @author sk
 */
@Slf4j
@Tag(name = "工作台首页")
@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final FlowEngineService flowEngineService;
    private final CarbonCopyService carbonCopyService;
    private final UserService userService;
    private final MessageCenterService messageCenterService;
    private final LogService logService;
    private final PermissionService permissionService;

    @Operation(summary = "获取当前用户工作台首页真实聚合数据")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        Long userId = SecurityUtils.getUserId();
        String userIdStr = userId != null ? String.valueOf(userId) : null;

        // 1. 当前用户的真实待办与已办
        List<Map<String, Object>> todos = userIdStr != null
                ? flowEngineService.listTodoByHandler(userIdStr)
                : Collections.emptyList();
        List<Map<String, Object>> dones = userIdStr != null
                ? flowEngineService.listDoneByHandler(userIdStr)
                : Collections.emptyList();

        // 抄送给我的数量（过滤孤儿实例）
        long ccCount = 0;
        if (userIdStr != null) {
            var ccRecords = carbonCopyService.listByUser("user:" + userIdStr);
            if (ccRecords != null) {
                ccCount = ccRecords.stream()
                        .filter(r -> r.getInstanceId() == null || flowEngineService.getInstance(r.getInstanceId()) != null)
                        .count();
            }
        }

        // 去重后的已办流程数
        long doneInstanceCount = dones.stream()
                .map(m -> m.get("instanceId"))
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .count();

        // 2. 真实待办时间维度统计（今日新增 / 超24小时待办 / 今日完成）
        LocalDate today = LocalDate.now();
        LocalDateTime dayAgo = LocalDateTime.now().minusHours(24);
        long todayNewTodoCount = 0;
        long overdueTodoCount = 0;
        Map<String, Integer> categoryCounter = new LinkedHashMap<>();

        for (Map<String, Object> todo : todos) {
            LocalDateTime createTime = toLocalDateTime(todo.get("createTime"));
            if (createTime != null) {
                if (createTime.toLocalDate().equals(today)) {
                    todayNewTodoCount++;
                }
                if (createTime.isBefore(dayAgo)) {
                    overdueTodoCount++;
                }
            }
            String category = String.valueOf(todo.getOrDefault("flowName", "审批流程"));
            if (!StringUtils.hasText(category) || "null".equals(category)) {
                category = "审批流程";
            }
            categoryCounter.merge(category, 1, Integer::sum);
        }

        long todayDoneCount = 0;
        for (Map<String, Object> done : dones) {
            LocalDateTime finishTime = toLocalDateTime(done.get("updateTime"));
            if (finishTime == null) {
                finishTime = toLocalDateTime(done.get("createTime"));
            }
            if (finishTime != null && finishTime.toLocalDate().equals(today)) {
                todayDoneCount++;
            }
        }

        // 按流程分类汇总待办占比
        int totalTodos = todos.size();
        List<Map<String, Object>> todoCategoryStats = new ArrayList<>();
        categoryCounter.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .forEach(entry -> {
                    int val = entry.getValue();
                    int pct = totalTodos > 0 ? Math.round(val * 100f / totalTodos) : 0;
                    Map<String, Object> stat = new LinkedHashMap<>();
                    stat.put("label", entry.getKey());
                    stat.put("value", val);
                    stat.put("percent", pct);
                    todoCategoryStats.add(stat);
                });

        // 3. 首页待办列表（取前 8 条，已按创建时间倒序且携带语义化 bizTitle）
        List<Map<String, Object>> topTodos = new ArrayList<>();
        for (int i = 0; i < Math.min(todos.size(), 8); i++) {
            Map<String, Object> t = todos.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", t.get("id"));
            item.put("instanceId", t.get("instanceId"));
            item.put("bizTitle", t.get("bizTitle"));
            item.put("flowName", t.get("flowName"));
            item.put("nodeName", t.get("nodeName"));
            item.put("businessLabel", t.get("businessLabel"));
            item.put("createTime", t.get("createTime"));
            topTodos.add(item);
        }

        // 4. 系统用户总数 & 当前用户未读消息数
        long userCount = userService.count();
        long unreadMessageCount = userId != null ? messageCenterService.countUnread(userId) : 0L;

        // 5. 最近动态（管理员展示真实系统操作日志，普通用户展示本人真实流程与站内消息动态）
        List<Map<String, Object>> activities = buildRealActivities(userId, dones);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userCount", userCount);
        result.put("todoCount", totalTodos);
        result.put("doneCount", doneInstanceCount);
        result.put("ccCount", ccCount);
        result.put("unreadMessageCount", unreadMessageCount);
        result.put("todayNewTodoCount", todayNewTodoCount);
        result.put("overdueTodoCount", overdueTodoCount);
        result.put("todayDoneCount", todayDoneCount);
        result.put("todoCategoryStats", todoCategoryStats);
        result.put("todoList", topTodos);
        result.put("activities", activities);
        return Result.success(result);
    }

    private List<Map<String, Object>> buildRealActivities(Long userId, List<Map<String, Object>> dones) {
        List<Map<String, Object>> activities = new ArrayList<>();
        boolean canViewSysLogs = SecurityUtils.isRoot() || permissionService.hasPerm("sys:log:list");

        if (canViewSysLogs) {
            try {
                Page<SysLog> logPage = logService.page(
                        new Page<>(1, 8, false),
                        new LambdaQueryWrapper<SysLog>()
                                .orderByDesc(SysLog::getCreateTime)
                );
                if (logPage != null && logPage.getRecords() != null) {
                    for (SysLog l : logPage.getRecords()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("id", String.valueOf(l.getId()));
                        String actor = StringUtils.hasText(l.getOperatorName()) ? l.getOperatorName() : "系统";
                        String desc = StringUtils.hasText(l.getTitle())
                                ? l.getTitle()
                                : (StringUtils.hasText(l.getContent()) ? l.getContent() : l.getRequestUri());
                        row.put("content", actor + "：" + (desc != null ? desc : "系统操作"));
                        row.put("time", l.getCreateTime() != null ? l.getCreateTime().format(DT_FMT) : "-");
                        row.put("type", "log");
                        activities.add(row);
                    }
                }
            } catch (Exception e) {
                log.warn("[Dashboard] 加载系统操作日志动态失败: {}", e.getMessage());
            }
        }

        if (!activities.isEmpty()) {
            return activities;
        }

        // 普通用户或无系统日志时：汇总当前用户最近的站内消息与流程办理动态
        if (userId != null) {
            try {
                Page<SysMessage> msgPage = messageCenterService.pageMyMessages(userId, null, 1, 6);
                if (msgPage != null && msgPage.getRecords() != null) {
                    for (SysMessage msg : msgPage.getRecords()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("id", "msg-" + msg.getId());
                        String text = StringUtils.hasText(msg.getContent()) ? msg.getContent() : msg.getTitle();
                        row.put("content", text);
                        row.put("time", msg.getCreateTime() != null ? msg.getCreateTime().format(DT_FMT) : "-");
                        row.put("type", "workflow".equals(msg.getBizType()) ? "workflow" : "message");
                        if ("workflow".equals(msg.getBizType()) && StringUtils.hasText(msg.getBizId())) {
                            row.put("instanceId", msg.getBizId());
                        }
                        activities.add(row);
                    }
                }
            } catch (Exception e) {
                log.warn("[Dashboard] 加载消息动态失败: {}", e.getMessage());
            }
        }

        if (activities.size() < 8 && dones != null) {
            for (int i = 0; i < Math.min(dones.size(), 8 - activities.size()); i++) {
                Map<String, Object> d = dones.get(i);
                String bizTitle = String.valueOf(d.getOrDefault("bizTitle", d.getOrDefault("flowName", "流程")));
                String nodeName = String.valueOf(d.getOrDefault("nodeName", ""));
                String action = String.valueOf(d.getOrDefault("skipTypeName", "已处理"));
                LocalDateTime t = toLocalDateTime(d.get("updateTime"));
                if (t == null) {
                    t = toLocalDateTime(d.get("createTime"));
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", "done-" + d.get("id"));
                row.put("content", "处理「" + bizTitle + "」" + (StringUtils.hasText(nodeName) ? " - " + nodeName : "") + "（" + action + "）");
                row.put("time", t != null ? t.format(DT_FMT) : "-");
                row.put("type", "workflow");
                row.put("instanceId", d.get("instanceId"));
                activities.add(row);
            }
        }
        return activities;
    }

    private LocalDateTime toLocalDateTime(Object obj) {
        if (obj == null) {
            return null;
        }
        if (obj instanceof LocalDateTime ldt) {
            return ldt;
        }
        if (obj instanceof Date d) {
            return Instant.ofEpochMilli(d.getTime()).atZone(ZoneId.systemDefault()).toLocalDateTime();
        }
        return null;
    }
}
