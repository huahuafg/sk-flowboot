package com.sk.boot.flowengine.controller;

import cn.hutool.json.JSONUtil;
import com.sk.boot.common.annotation.RepeatSubmit;
import com.sk.boot.common.result.Result;
import com.sk.boot.flowengine.model.dto.FlowActionDTO;
import com.sk.boot.flowengine.model.dto.FlowApproveDTO;
import com.sk.boot.flowengine.model.dto.FlowStartDTO;
import com.sk.boot.flowengine.service.CarbonCopyService;
import com.sk.boot.flowengine.service.FlowCodeService;
import com.sk.boot.flowengine.service.FlowEngineService;
import com.sk.boot.flowengine.service.FlowFieldPermissionService;
import com.sk.boot.flowengine.service.FlowTaskFacade;
import com.sk.boot.framework.security.util.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.entity.Instance;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 流程审批接口
 * <p>
 * 路径统一以 /api/v1/flow 暴露，独立于设计器自身的 /warm-flow/** 接口。
 * 设计器相关接口由 Warm-Flow starter 自带，前缀 /warm-flow。
 * 业务动作统一走 FlowTaskFacade（引擎执行 + 审计哈希链存证）。
 * </p>
 *
 * @author sk
 */
@Tag(name = "流程审批")
@RestController
@RequestMapping("/api/v1/flow")
@RequiredArgsConstructor
public class FlowController {

    private final FlowTaskFacade flowTaskFacade;
    private final FlowEngineService flowEngineService;
    private final FlowFieldPermissionService flowFieldPermissionService;
    private final CarbonCopyService carbonCopyService;
    private final FlowCodeService flowCodeService;

    @Operation(summary = "取下一个流程编码", description = "规则：F-yyyyMM-xxxxx，5位月内序号，每月从00001重置")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:edit')")
    @GetMapping("/code/next-flow")
    public Result<String> nextFlowCode() {
        return Result.success(flowCodeService.nextFlowCode());
    }

    @Operation(summary = "发起流程")
    @RepeatSubmit
    @PostMapping("/start")
    public Result<?> startFlow(@Valid @RequestBody FlowStartDTO dto) {
        // 强制使用当前登录用户，禁止客户端伪造 handler
        dto.setHandler(currentUserIdStr());
        flowTaskFacade.start(dto);
        return Result.success();
    }

    @Operation(summary = "审批(通过/退回)")
    @RepeatSubmit
    @PostMapping("/approve")
    public Result<?> approve(@Valid @RequestBody FlowApproveDTO dto) {
        dto.setHandler(currentUserIdStr());
        if (!flowEngineService.checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行审批操作");
        }
        flowTaskFacade.approve(dto);
        return Result.success();
    }

    @Operation(summary = "撤销流程")
    @RepeatSubmit
    @PostMapping("/revoke")
    public Result<?> revoke(@Valid @RequestBody FlowActionDTO dto) {
        dto.setHandler(currentUserIdStr());
        if (!flowEngineService.checkTaskHandlerPermission(null, dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行该操作");
        }
        flowTaskFacade.revoke(dto);
        return Result.success();
    }

    @Operation(summary = "转办")
    @RepeatSubmit
    @PostMapping("/transfer")
    public Result<?> transfer(@Valid @RequestBody FlowApproveDTO dto) {
        dto.setHandler(currentUserIdStr());
        if (!flowEngineService.checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行转办操作");
        }
        if (!flowEngineService.checkNodeActionPermission(dto.getTaskId(), dto.getInstanceId(), "3")) {
            return Result.failed("当前节点未开启转办权限");
        }
        flowTaskFacade.transfer(dto);
        return Result.success();
    }

    @Operation(summary = "委派")
    @RepeatSubmit
    @PostMapping("/delegate")
    public Result<?> delegate(@Valid @RequestBody FlowApproveDTO dto) {
        dto.setHandler(currentUserIdStr());
        if (!flowEngineService.checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行委派操作");
        }
        if (!flowEngineService.checkNodeActionPermission(dto.getTaskId(), dto.getInstanceId(), "2")) {
            return Result.failed("当前节点未开启委派权限");
        }
        flowTaskFacade.depute(dto);
        return Result.success();
    }

    @Operation(summary = "加签")
    @RepeatSubmit
    @PostMapping("/add-sign")
    public Result<?> addSign(@Valid @RequestBody FlowApproveDTO dto) {
        dto.setHandler(currentUserIdStr());
        if (!flowEngineService.checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行加签操作");
        }
        if (!flowEngineService.checkNodeActionPermission(dto.getTaskId(), dto.getInstanceId(), "6")) {
            return Result.failed("当前节点未开启加签权限");
        }
        flowTaskFacade.addSign(dto);
        return Result.success();
    }

    @Operation(summary = "减签")
    @RepeatSubmit
    @PostMapping("/reduction")
    public Result<?> reduction(@Valid @RequestBody FlowApproveDTO dto) {
        dto.setHandler(currentUserIdStr());
        if (!flowEngineService.checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行减签操作");
        }
        if (!flowEngineService.checkNodeActionPermission(dto.getTaskId(), dto.getInstanceId(), "7")) {
            return Result.failed("当前节点未开启减签权限");
        }
        flowTaskFacade.reduction(dto);
        return Result.success();
    }

    @Operation(summary = "终止流程")
    @RepeatSubmit
    @PostMapping("/terminate")
    public Result<?> terminate(@Valid @RequestBody FlowActionDTO dto) {
        dto.setHandler(currentUserIdStr());
        if (!flowEngineService.isFlowAdmin()
                && !flowEngineService.checkInstanceHandlerPermission(dto.getInstanceId())) {
            return Result.failed("您不是当前流程的办理人，无法执行终止操作");
        }
        if (!flowEngineService.checkNodeActionPermission(null, dto.getInstanceId(), "8")) {
            return Result.failed("当前节点未开启终止流程权限");
        }
        boolean terminated = flowTaskFacade.terminate(dto);
        if (terminated) {
            return Result.success();
        } else {
            return Result.failed("终止流程失败，可能流程已结束或非激活状态");
        }
    }

    private String currentUserIdStr() {
        Long userId = SecurityUtils.getUserId();
        return userId != null ? String.valueOf(userId) : null;
    }

    @Operation(summary = "我的待办")
    @GetMapping("/todo")
    public Result<?> todo() {
        Long userId = SecurityUtils.getUserId();
        return Result.success(flowEngineService.listTodoByHandler(userId != null ? String.valueOf(userId) : null));
    }

    @Operation(summary = "我的已办")
    @GetMapping("/done")
    public Result<?> done() {
        Long userId = SecurityUtils.getUserId();
        return Result.success(flowEngineService.listDoneByHandler(userId != null ? String.valueOf(userId) : null));
    }

    @Operation(summary = "已发布流程定义列表")
    @GetMapping("/definitions")
    public Result<?> definitions() {
        return Result.success(flowEngineService.listDefinitions());
    }

    @Operation(summary = "查询当前用户是否有权限发起指定流程")
    @GetMapping("/start-permission")
    public Result<?> startPermission(@RequestParam String flowCode) {
        boolean hasPerm = flowEngineService.hasStartPermission(flowCode);
        // 如果没权限，同时返回流程名称（方便前端显示提示）
        if (!hasPerm) {
            org.dromara.warm.flow.core.entity.Definition def = flowEngineService.getPublishedByCode(flowCode);
            if (def != null) {
                return Result.success(Map.of(
                        "hasPermission", false,
                        "flowName", def.getFlowName()
                ));
            }
            return Result.success(Map.of("hasPermission", false));
        }
        return Result.success(Map.of("hasPermission", true));
    }

    @Operation(summary = "获取当前用户有权限发起的流程定义列表")
    @GetMapping("/definitions/authorized")
    public Result<?> authorizedDefinitions() {
        List<org.dromara.warm.flow.core.entity.Definition> allDefs = flowEngineService.listDefinitions();
        List<org.dromara.warm.flow.core.entity.Definition> authorized = allDefs.stream()
                .filter(def -> flowEngineService.hasStartPermission(def.getFlowCode()))
                .toList();
        return Result.success(authorized);
    }

    @Operation(summary = "流程实例详情（含流程名称和下一步节点信息）")
    @GetMapping("/instance/{instanceId}")
    public Result<?> instanceDetail(@PathVariable Long instanceId) {
        if (!flowEngineService.checkInstanceReadPermission(instanceId)) {
            return Result.failed("无权查看该流程实例");
        }
        org.dromara.warm.flow.core.entity.Instance instance = flowEngineService.getInstance(instanceId);
        if (instance == null) {
            return Result.failed("流程实例不存在");
        }
        // 手动构建返回 Map，避免 Jackson 类型转换问题
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("id", String.valueOf(instance.getId()));
        result.put("createTime", instance.getCreateTime());
        result.put("updateTime", instance.getUpdateTime());
        result.put("createBy", instance.getCreateBy());
        result.put("definitionId", String.valueOf(instance.getDefinitionId()));
        result.put("flowName", instance.getFlowName());
        result.put("bizTitle", flowEngineService.buildBizTitle(
                instanceId, instance.getBusinessId(), instance.getFlowName(), instance.getCreateBy()));
        // 获取 flowCode（从流程定义）
        org.dromara.warm.flow.core.entity.Definition definition = FlowEngine.defService().getById(instance.getDefinitionId());
        result.put("flowCode", definition != null ? definition.getFlowCode() : "");
        result.put("businessId", instance.getBusinessId() != null ? String.valueOf(instance.getBusinessId()) : null);
        result.put("nodeType", instance.getNodeType());
        result.put("nodeCode", instance.getNodeCode());
        result.put("nodeName", instance.getNodeName());
        result.put("variable", instance.getVariable());
        result.put("flowStatus", instance.getFlowStatus() != null ? String.valueOf(instance.getFlowStatus()) : null);
        result.put("activityStatus", instance.getActivityStatus());
        result.put("defJson", instance.getDefJson());
        result.put("ext", instance.getExt());
        // 补充发起人显示名称（部门-姓名）
        result.put("createByName", flowEngineService.resolveUserDisplayName(instance.getCreateBy()));
        // 补充当前节点处理人信息
        result.put("currentNodeHandlers", flowEngineService.getCurrentNodeHandlers(instanceId));
        // 补充当前用户在该实例下的待办任务ID（直接从实例的任务列表匹配，避免listTodo因关联ID不匹配导致错误）
        Long currentTaskId = flowEngineService.getCurrentUserTaskId(instanceId);
        result.put("currentTaskId", currentTaskId != null ? String.valueOf(currentTaskId) : null);
        if (currentTaskId != null) {
            org.dromara.warm.flow.core.entity.Task curTask = FlowEngine.taskService().getById(currentTaskId);
            result.put("currentTaskNodeCode", curTask != null ? curTask.getNodeCode() : null);
        } else {
            result.put("currentTaskNodeCode", null);
        }
        // 当前节点扩展属性（含按钮权限配置），驱动审批操作区按钮显隐
        result.put("currentNodeExt", resolveCurrentNodeExt(instance));
        return Result.success(result);
    }

    @Operation(summary = "驳回预览（退回目标节点 + 一票否决影响范围）")
    @GetMapping("/instance/{instanceId}/reject-preview")
    public Result<?> rejectPreview(@PathVariable Long instanceId,
                                   @RequestParam(value = "taskId", required = false) Long taskId) {
        if (!flowEngineService.checkInstanceReadPermission(instanceId)) {
            return Result.failed("无权查看该流程实例");
        }
        return Result.success(flowEngineService.previewReject(instanceId, taskId));
    }

    /**
     * 解析流程实例当前节点的扩展属性 Map（直接查 flow_node.ext，兼容并行分支多节点编码）。
     */
    private Map<String, Object> resolveCurrentNodeExt(Instance instance) {
        if (instance == null) {
            return java.util.Collections.emptyMap();
        }
        try {
            String curCode = instance.getNodeCode();
            if (!org.springframework.util.StringUtils.hasText(curCode)) {
                return java.util.Collections.emptyMap();
            }
            // 并行分支时 nodeCode 可能为 "code1,code2" 形式，拆分后任一匹配
            java.util.Set<String> curCodes = new java.util.HashSet<>();
            for (String c : curCode.split(",")) {
                if (org.springframework.util.StringUtils.hasText(c)) {
                    curCodes.add(c.trim());
                }
            }
            List<org.dromara.warm.flow.core.entity.Node> nodes = FlowEngine.nodeService().list(
                    FlowEngine.newNode().setDefinitionId(instance.getDefinitionId()));
            if (nodes == null) {
                return java.util.Collections.emptyMap();
            }
            for (org.dromara.warm.flow.core.entity.Node node : nodes) {
                if (node.getNodeCode() != null && curCodes.contains(node.getNodeCode())
                        && org.springframework.util.StringUtils.hasText(node.getExt())) {
                    Map<String, String> extMap = FlowEngine.nodeService().getExt(node);
                    return extMap != null ? new java.util.LinkedHashMap<>(extMap) : java.util.Collections.emptyMap();
                }
            }
            return java.util.Collections.emptyMap();
        } catch (Exception e) {
            return java.util.Collections.emptyMap();
        }
    }

    @Operation(summary = "流程实例可视化流程图数据（含已走/当前/未走高亮、处理人与审批记录）")
    @GetMapping("/instance/{instanceId}/chart")
    public Result<?> instanceChart(@PathVariable Long instanceId) {
        if (!flowEngineService.checkInstanceReadPermission(instanceId)) {
            return Result.failed("无权查看该流程流程图");
        }
        Map<String, Object> chart = flowEngineService.getInstanceFlowChart(instanceId);
        if (chart == null) {
            return Result.failed("流程实例或流程图数据不存在");
        }
        return Result.success(chart);
    }

    @Operation(summary = "流程审批轨迹")
    @GetMapping("/instance/{instanceId}/trace")
    public Result<?> instanceTrace(@PathVariable Long instanceId) {
        if (!flowEngineService.checkInstanceReadPermission(instanceId)) {
            return Result.failed("无权查看该流程审批轨迹");
        }
        List<org.dromara.warm.flow.core.entity.HisTask> hisTasks = flowEngineService.listHisByInstance(instanceId);
        // 按 ID（雪花，时间有序）升序，保证轨迹按实际发生顺序展示（驳回重走后同一节点会出现多次）
        if (hisTasks != null) {
            hisTasks.sort(java.util.Comparator.comparingLong(org.dromara.warm.flow.core.entity.HisTask::getId));
        }
        // 将 HisTask 转为 Map 并补充 approverName 与 nodeType
        List<Map<String, Object>> result = new java.util.ArrayList<>();
        if (hisTasks != null) {
            for (org.dromara.warm.flow.core.entity.HisTask hisTask : hisTasks) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", hisTask.getId() != null ? String.valueOf(hisTask.getId()) : null);
                item.put("nodeCode", hisTask.getNodeCode());
                item.put("nodeName", hisTask.getNodeName());
                item.put("nodeType", hisTask.getNodeType());
                item.put("targetNodeCode", hisTask.getTargetNodeCode());
                item.put("targetNodeName", hisTask.getTargetNodeName());
                item.put("approver", hisTask.getApprover());
                // 解析审批人显示名称
                item.put("approverName", flowEngineService.resolveUserDisplayName(hisTask.getApprover()));
                item.put("skipType", hisTask.getSkipType());
                // 任务状态：开始节点统一展示「已提交」；审批节点按 1审批中 2审批通过 8已完成 9已退回 10已失效
                item.put("flowStatus", hisTask.getFlowStatus());
                item.put("flowStatusLabel", flowEngineService.formatHisStatusLabel(
                        hisTask.getFlowStatus(), hisTask.getNodeType(), hisTask.getSkipType()));
                item.put("message", hisTask.getMessage());
                item.put("createTime", hisTask.getCreateTime());
                item.put("updateTime", hisTask.getUpdateTime());
                result.add(item);
            }
        }
        return Result.success(result);
    }

    @Operation(summary = "审批通过后下一步节点（含网关穿透，返回审批节点列表）")
    @GetMapping("/instance/{instanceId}/next-nodes")
    public Result<List<Map<String, String>>> nextNodes(
            @PathVariable Long instanceId,
            @RequestParam(required = false) String nodeCode,
            @RequestParam(required = false) String variables) {
        if (!flowEngineService.checkInstanceReadPermission(instanceId)) {
            return Result.failed("无权查看该流程实例");
        }
        Map<String, Object> varMap = null;
        if (variables != null && !variables.isBlank() && JSONUtil.isTypeJSONObject(variables)) {
            varMap = JSONUtil.parseObj(variables);
        }
        return Result.success(flowEngineService.getNextNodeInfo(instanceId, nodeCode, varMap));
    }

    @Operation(summary = "预览下一步节点及处理人（通用接口，任何节点均可调用）")
    @PostMapping("/preview-next-nodes")
    public Result<List<Map<String, Object>>> previewNextNodes(@RequestBody Map<String, Object> params) {
        String flowCode = (String) params.get("flowCode");
        String nodeCode = (String) params.get("nodeCode");
        @SuppressWarnings("unchecked")
        Map<String, Object> variables = (Map<String, Object>) params.get("variables");
        Long instanceId = null;
        Object rawInsId = params.get("instanceId");
        if (rawInsId instanceof Number n) {
            instanceId = n.longValue();
        } else if (rawInsId != null && String.valueOf(rawInsId).trim().matches("\\d+")) {
            instanceId = Long.parseLong(String.valueOf(rawInsId).trim());
        }
        return Result.success(flowEngineService.previewNextNodes(flowCode, nodeCode, variables, instanceId));
    }

    @Operation(summary = "节点字段权限配置（从设计器节点 ext 字段读取）")
    @GetMapping("/field-permission")
    public Result<Map<String, String>> fieldPermission(@RequestParam String flowCode, @RequestParam String nodeCode) {
        Map<String, String> permissions = flowFieldPermissionService.getPermissionsByFlowAndNode(flowCode, nodeCode);
        return Result.success(permissions);
    }

    @Operation(summary = "抄送给我的")
    @GetMapping("/cc/me")
    public Result<?> ccMe() {
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            return Result.success(java.util.Collections.emptyList());
        }
        List<com.sk.boot.flowengine.model.entity.FlowCarbonCopy> records =
                carbonCopyService.listByUser("user:" + userId);
        // 补充流程名称，并确保 Long ID 以字符串返回（避免 JS 精度丢失）
        List<Map<String, Object>> result = new java.util.ArrayList<>();
        if (records != null) {
            for (com.sk.boot.flowengine.model.entity.FlowCarbonCopy r : records) {
                // 过滤已被重置/逻辑删除的孤儿流程实例，防止前端点击详情报错
                Instance ins = r.getInstanceId() != null ? flowEngineService.getInstance(r.getInstanceId()) : null;
                if (r.getInstanceId() != null && ins == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", r.getId() != null ? String.valueOf(r.getId()) : null);
                item.put("instanceId", r.getInstanceId() != null ? String.valueOf(r.getInstanceId()) : null);
                item.put("taskId", r.getTaskId() != null ? String.valueOf(r.getTaskId()) : null);
                item.put("nodeName", r.getNodeName());
                item.put("flowCode", r.getFlowCode());
                item.put("businessId", r.getBusinessId() != null ? String.valueOf(r.getBusinessId()) : null);
                item.put("readFlag", r.getReadFlag());
                item.put("createTime", r.getCreateTime());
                org.dromara.warm.flow.core.entity.Definition def = flowEngineService.getPublishedByCode(r.getFlowCode());
                String flowName = (ins != null && ins.getFlowName() != null)
                        ? ins.getFlowName()
                        : (def != null ? def.getFlowName() : r.getFlowCode());
                String starterRef = ins != null ? ins.getCreateBy() : null;
                String starterShortName = flowEngineService.resolveUserShortName(starterRef);
                item.put("flowName", flowName);
                item.put("createBy", starterRef);
                item.put("createByName", org.springframework.util.StringUtils.hasText(starterShortName)
                        ? starterShortName : flowEngineService.resolveUserDisplayName(starterRef));
                item.put("businessLabel", flowEngineService.buildBusinessLabel(r.getInstanceId(), r.getBusinessId()));
                item.put("bizTitle", flowEngineService.buildBizTitle(r.getInstanceId(), r.getBusinessId(), flowName, starterRef));
                item.put("version", flowEngineService.resolveInstanceVersion(r.getInstanceId()));
                result.add(item);
            }
        }
        return Result.success(result);
    }

    // ==================== 流程实例管理（由菜单权限码 flow:instance:admin 驱动） ====================

    @Operation(summary = "[管理员] 全量流程实例列表")
    @PreAuthorize("@ss.hasPerm('flow:instance:admin')")
    @GetMapping("/admin/instances")
    public Result<?> adminInstances() {
        return Result.success(flowEngineService.listInstancesForAdmin());
    }

    @Operation(summary = "[管理员] 重置流程实例：删除流程数据，保留业务表单")
    @PreAuthorize("@ss.hasPerm('flow:instance:admin')")
    @RepeatSubmit
    @PostMapping("/admin/instances/{id}/reset")
    public Result<?> adminReset(@PathVariable Long id) {
        if (!flowEngineService.resetInstanceForAdmin(id)) {
            return Result.failed("流程实例不存在");
        }
        return Result.success();
    }

    // ==================== 流程定义管理（由菜单/按钮权限码 flow:def:* 驱动） ====================

    @Operation(summary = "流程定义列表（含未发布）")
    @PreAuthorize("@ss.hasAnyPerm('flow:def:list', 'flow:design:edit')")
    @GetMapping("/def/list")
    public Result<?> defList(@Parameter(description = "搜索关键字（流程名称/编码）") @RequestParam(required = false) String keyword) {
        return Result.success(flowEngineService.listDefinitionsByKeyword(keyword));
    }

    @Operation(summary = "流程定义详情")
    @PreAuthorize("@ss.hasAnyPerm('flow:def:list', 'flow:design:edit')")
    @GetMapping("/def/{id}")
    public Result<?> defDetail(@PathVariable Long id) {
        return Result.success(flowEngineService.getDefinitionById(id));
    }

    @Operation(summary = "发布流程定义")
    @PreAuthorize("@ss.hasAnyPerm('flow:def:edit', 'flow:design:edit')")
    @PutMapping("/def/{id}/publish")
    public Result<?> defPublish(@PathVariable Long id) {
        return Result.judge(flowEngineService.publishDef(id));
    }

    @Operation(summary = "查询流程定义下运行中的实例数量")
    @PreAuthorize("@ss.hasAnyPerm('flow:def:list', 'flow:design:edit')")
    @GetMapping("/def/{id}/running-count")
    public Result<?> defRunningCount(@PathVariable Long id) {
        return Result.success(flowEngineService.countRunningInstances(id));
    }

    @Operation(summary = "取消发布流程定义")
    @PreAuthorize("@ss.hasAnyPerm('flow:def:edit', 'flow:design:edit')")
    @PutMapping("/def/{id}/unpublish")
    public Result<?> defUnPublish(@PathVariable Long id) {
        long running = flowEngineService.countRunningInstances(id);
        if (running > 0) {
            return Result.failed("当前流程有" + running + "个实例正在运行，无法取消发布。请等待所有流程结束后再操作。");
        }
        return Result.judge(flowEngineService.unPublishDef(id));
    }

    @Operation(summary = "激活流程定义")
    @PreAuthorize("@ss.hasAnyPerm('flow:def:edit', 'flow:design:edit')")
    @PutMapping("/def/{id}/active")
    public Result<?> defActive(@PathVariable Long id) {
        return Result.judge(flowEngineService.activeDef(id));
    }

    @Operation(summary = "挂起流程定义")
    @PreAuthorize("@ss.hasAnyPerm('flow:def:edit', 'flow:design:edit')")
    @PutMapping("/def/{id}/inactive")
    public Result<?> defInactive(@PathVariable Long id) {
        return Result.judge(flowEngineService.unActiveDef(id));
    }

    @Operation(summary = "复制流程定义")
    @PreAuthorize("@ss.hasAnyPerm('flow:def:edit', 'flow:design:edit')")
    @PostMapping("/def/{id}/copy")
    public Result<?> defCopy(@PathVariable Long id) {
        return Result.judge(flowEngineService.copyDef(id));
    }

    @Operation(summary = "删除流程定义")
    @PreAuthorize("@ss.hasPerm('flow:def:delete')")
    @DeleteMapping("/def/{id}")
    public Result<?> defRemove(@PathVariable Long id) {
        long running = flowEngineService.countRunningInstances(id);
        if (running > 0) {
            return Result.failed("当前流程有" + running + "个实例正在运行，无法删除。请等待所有流程结束后再操作。");
        }
        return Result.judge(flowEngineService.removeDef(id));
    }

    @Operation(summary = "导出流程定义JSON")
    @PreAuthorize("@ss.hasAnyPerm('flow:def:list', 'flow:design:edit')")
    @GetMapping("/def/{id}/export")
    public Result<?> defExport(@PathVariable Long id) {
        return Result.success(flowEngineService.exportDefJson(id));
    }
}
