package com.sk.boot.flowengine.controller;

import com.sk.boot.common.result.Result;
import com.sk.boot.flowengine.service.FlowBizSyncService;
import com.sk.boot.flowengine.service.FlowFormConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 流程-表单绑定 / 字段清单 接口（表驱动、多表、可维护）
 *
 * <p>路径统一 /api/v1/flow/form：
 * <ul>
 *   <li>设计器「绑定表单」Tab 调用 tables / columns / config(save/delete) — 仅流程管理员/系统管理员可访问</li>
 *   <li>运行态动态表单与业务路由调用 resolve-flow / config(get) / fields — 登录用户可读</li>
 * </ul>
 *
 * @author sk
 */
@Tag(name = "流程表单配置")
@RestController
@RequestMapping("/api/v1/flow/form")
@RequiredArgsConstructor
public class FlowFormConfigController {

    private final FlowFormConfigService flowFormConfigService;
    private final FlowBizSyncService flowBizSyncService;

    @Operation(summary = "按业务主表(+业务类型标识)解析绑定的流程编码")
    @GetMapping("/resolve-flow")
    public Result<String> resolveFlow(@RequestParam String mainTable,
                                      @RequestParam(required = false) String bizType) {
        if (!FlowFormConfigService.isAllowedBusinessTable(mainTable)) {
            return Result.failed("非法的业务主表名");
        }
        return Result.success(flowBizSyncService.resolveFlowCodeByMainTable(mainTable, bizType));
    }

    @Operation(summary = "列出业务表（供绑定主表下拉，排除系统表）")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:edit')")
    @GetMapping("/tables")
    public Result<List<FlowFormConfigService.TableMeta>> tables() {
        return Result.success(flowFormConfigService.listTables());
    }

    @Operation(summary = "读取某表所有列（表.列+注释+MySQL类型+主键/审计标记）")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:edit')")
    @GetMapping("/columns")
    public Result<List<FlowFormConfigService.ColumnMeta>> columns(@RequestParam String table) {
        return Result.success(flowFormConfigService.listTableColumns(table));
    }

    @Operation(summary = "获取 flow 的绑定配置+字段清单")
    @GetMapping("/{flowCode}/config")
    public Result<FlowFormConfigService.FormConfigVO> config(@PathVariable String flowCode) {
        return Result.success(flowFormConfigService.getConfig(flowCode));
    }

    @Operation(summary = "保存 flow 绑定配置+字段清单（主表必填）")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:edit')")
    @PostMapping("/{flowCode}/config")
    public Result<?> saveConfig(@PathVariable String flowCode,
                                @RequestBody FlowFormConfigService.SaveConfigRequest req) {
        if (req == null || flowCode == null || flowCode.isBlank()) {
            return Result.failed("flowCode 不能为空");
        }
        // 强制以路径 flowCode 为准，防止请求体篡改其他流程的表单绑定
        FlowFormConfigService.SaveConfigRequest normalized = new FlowFormConfigService.SaveConfigRequest(
                flowCode.trim(), req.flowName(), req.mainTable(), req.bizType(),
                req.statusField(), req.messageField(), req.flowInstanceField(), req.fields()
        );
        flowFormConfigService.saveConfig(normalized);
        return Result.success();
    }

    @Operation(summary = "该 flow 的可配字段清单（供「字段权限」Tab）")
    @GetMapping("/{flowCode}/fields")
    public Result<List<FlowFormConfigService.FieldItem>> fields(@PathVariable String flowCode) {
        return Result.success(flowFormConfigService.listFieldsForPermission(flowCode));
    }

    @Operation(summary = "删除 flow 的绑定配置及字段清单")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:edit')")
    @DeleteMapping("/{flowCode}/config")
    public Result<?> deleteConfig(@PathVariable String flowCode) {
        flowFormConfigService.deleteConfig(flowCode);
        return Result.success();
    }
}
