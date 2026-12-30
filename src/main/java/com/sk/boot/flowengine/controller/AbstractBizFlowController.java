package com.sk.boot.flowengine.controller;

import com.sk.boot.common.annotation.RepeatSubmit;
import com.sk.boot.common.result.Result;
import com.sk.boot.flowengine.model.dto.FlowActionDTO;
import com.sk.boot.flowengine.model.dto.FlowApproveDTO;
import com.sk.boot.flowengine.service.AbstractBizFlowService;
import com.sk.boot.flowengine.service.FlowEngineService;
import com.sk.boot.framework.security.util.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

/**
 * 业务流程 Controller 公共抽象父类（模板方法）
 *
 * <p>统一封装业务单据与 7 个审批动作的安全防线：
 * <ol>
 *   <li>所有写操作强制覆写 {@code handler = 当前登录用户ID}，防止客户端伪造审批人；</li>
 *   <li>所有审批端点强制校验 {@code bizId} 与 {@code instanceId/taskId} 归属一致，防止跨单据篡改；</li>
 *   <li>校验当前用户办理人身份及节点按钮权限（{@code new_tabs1}）；</li>
 *   <li>详情查询强制校验单据归属人或流程参与人/管理员可见性，防止水平越权（IDOR）；</li>
 *   <li>写操作默认加 {@link RepeatSubmit} 防止并发重复提交。</li>
 * </ol>
 *
 * @param <T> 业务单据实体类型
 * @author sk
 */
public abstract class AbstractBizFlowController<T> {

    /** 业务 Service（由子类提供，提供审批动作与状态同步的通用实现） */
    protected abstract AbstractBizFlowService<T> getBizService();

    /** 引擎服务（办理人权限与实例可见性校验），由子类注入返回 */
    protected abstract FlowEngineService getFlowEngineService();

    /** 保存草稿（业务专属：填充申请人/状态等业务字段） */
    protected abstract T doSaveDraft(T request);

    /** 发起流程（业务专属：组装流程变量、动态解析流程编码） */
    protected abstract T doStartFlow(T request);

    /* ==================== 业务单据接口 ==================== */

    @Operation(summary = "保存草稿")
    @RepeatSubmit
    @PostMapping("/draft")
    public Result<T> saveDraft(@Valid @RequestBody T request) {
        return Result.success(doSaveDraft(request));
    }

    @Operation(summary = "发起流程")
    @RepeatSubmit
    @PostMapping("/start")
    public Result<T> startFlow(@Valid @RequestBody T request) {
        return Result.success(doStartFlow(request));
    }

    @Operation(summary = "按业务ID查询详情")
    @GetMapping("/{bizId}")
    public Result<T> getById(@PathVariable Long bizId) {
        T biz = getBizService().getById(bizId);
        if (biz == null) {
            return Result.failed("业务单据不存在");
        }
        if (!canReadBiz(biz)) {
            return Result.failed("无权查看该业务单据");
        }
        return Result.success(biz);
    }

    @Operation(summary = "按流程实例ID查询业务单据（审批详情页）")
    @GetMapping("/instance/{instanceId}")
    public Result<T> getByInstanceId(@PathVariable Long instanceId) {
        if (!getFlowEngineService().checkInstanceReadPermission(instanceId)) {
            return Result.failed("无权查看该流程关联的业务单据");
        }
        return Result.success(getBizService().getByInstanceId(instanceId));
    }

    /* ==================== 通用审批接口（强制 handler 绑定 + bizId 归属校验 + 按钮权限校验） ==================== */

    @Operation(summary = "审批通过/驳回/驳回至指定节点（按 skipType 走）")
    @RepeatSubmit
    @PostMapping("/approve/{bizId}")
    public Result<?> approve(@Valid @RequestBody FlowApproveDTO dto, @PathVariable Long bizId) {
        enforceCurrentHandler(dto);
        if (!getBizService().verifyBizInstanceBinding(bizId, dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("业务单据与流程任务不匹配，拒绝操作");
        }
        if (!getFlowEngineService().checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行审批操作");
        }
        getBizService().approve(dto, bizId);
        return Result.success();
    }

    @Operation(summary = "撤销/驳回至指定节点")
    @RepeatSubmit
    @PostMapping("/revoke/{bizId}")
    public Result<?> revoke(@Valid @RequestBody FlowActionDTO dto, @PathVariable Long bizId) {
        enforceCurrentHandler(dto);
        if (!getBizService().verifyBizInstanceBinding(bizId, null, dto.getInstanceId())) {
            return Result.failed("业务单据与流程实例不匹配，拒绝操作");
        }
        if (!getFlowEngineService().checkTaskHandlerPermission(null, dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行驳回操作");
        }
        getBizService().revoke(dto, bizId);
        return Result.success();
    }

    @Operation(summary = "终止流程")
    @RepeatSubmit
    @PostMapping("/terminate/{bizId}")
    public Result<?> terminate(@Valid @RequestBody FlowActionDTO dto, @PathVariable Long bizId) {
        enforceCurrentHandler(dto);
        if (!getBizService().verifyBizInstanceBinding(bizId, null, dto.getInstanceId())) {
            return Result.failed("业务单据与流程实例不匹配，拒绝操作");
        }
        if (!getFlowEngineService().isFlowAdmin()
                && !getFlowEngineService().checkInstanceHandlerPermission(dto.getInstanceId())) {
            return Result.failed("您不是当前流程的办理人，无法执行终止操作");
        }
        if (!getFlowEngineService().checkNodeActionPermission(null, dto.getInstanceId(), "8")) {
            return Result.failed("当前节点未开启终止流程权限");
        }
        getBizService().terminate(dto, bizId);
        return Result.success();
    }

    @Operation(summary = "转办")
    @RepeatSubmit
    @PostMapping("/transfer/{bizId}")
    public Result<?> transfer(@Valid @RequestBody FlowApproveDTO dto, @PathVariable Long bizId) {
        enforceCurrentHandler(dto);
        if (!getBizService().verifyBizInstanceBinding(bizId, dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("业务单据与流程任务不匹配，拒绝操作");
        }
        if (!getFlowEngineService().checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行转办操作");
        }
        if (!getFlowEngineService().checkNodeActionPermission(dto.getTaskId(), dto.getInstanceId(), "3")) {
            return Result.failed("当前节点未开启转办权限");
        }
        getBizService().transfer(dto, bizId);
        return Result.success();
    }

    @Operation(summary = "委派")
    @RepeatSubmit
    @PostMapping("/delegate/{bizId}")
    public Result<?> delegate(@Valid @RequestBody FlowApproveDTO dto, @PathVariable Long bizId) {
        enforceCurrentHandler(dto);
        if (!getBizService().verifyBizInstanceBinding(bizId, dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("业务单据与流程任务不匹配，拒绝操作");
        }
        if (!getFlowEngineService().checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行委派操作");
        }
        if (!getFlowEngineService().checkNodeActionPermission(dto.getTaskId(), dto.getInstanceId(), "2")) {
            return Result.failed("当前节点未开启委派权限");
        }
        getBizService().delegate(dto, bizId);
        return Result.success();
    }

    @Operation(summary = "加签")
    @RepeatSubmit
    @PostMapping("/add-sign/{bizId}")
    public Result<?> addSign(@Valid @RequestBody FlowApproveDTO dto, @PathVariable Long bizId) {
        enforceCurrentHandler(dto);
        if (!getBizService().verifyBizInstanceBinding(bizId, dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("业务单据与流程任务不匹配，拒绝操作");
        }
        if (!getFlowEngineService().checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行加签操作");
        }
        if (!getFlowEngineService().checkNodeActionPermission(dto.getTaskId(), dto.getInstanceId(), "6")) {
            return Result.failed("当前节点未开启加签权限");
        }
        getBizService().addSign(dto, bizId);
        return Result.success();
    }

    @Operation(summary = "减签")
    @RepeatSubmit
    @PostMapping("/reduction/{bizId}")
    public Result<?> reduction(@Valid @RequestBody FlowApproveDTO dto, @PathVariable Long bizId) {
        enforceCurrentHandler(dto);
        if (!getBizService().verifyBizInstanceBinding(bizId, dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("业务单据与流程任务不匹配，拒绝操作");
        }
        if (!getFlowEngineService().checkTaskHandlerPermission(dto.getTaskId(), dto.getInstanceId())) {
            return Result.failed("您不是当前任务的办理人，无法执行减签操作");
        }
        if (!getFlowEngineService().checkNodeActionPermission(dto.getTaskId(), dto.getInstanceId(), "7")) {
            return Result.failed("当前节点未开启减签权限");
        }
        getBizService().reduction(dto, bizId);
        return Result.success();
    }

    /* ==================== 内部安全辅助方法 ==================== */

    private void enforceCurrentHandler(FlowApproveDTO dto) {
        Long userId = SecurityUtils.getUserId();
        dto.setHandler(userId != null ? String.valueOf(userId) : null);
    }

    private void enforceCurrentHandler(FlowActionDTO dto) {
        Long userId = SecurityUtils.getUserId();
        dto.setHandler(userId != null ? String.valueOf(userId) : null);
    }

    private boolean canReadBiz(T biz) {
        if (getFlowEngineService().isFlowAdmin()) {
            return true;
        }
        if (getBizService().isOwner(biz)) {
            return true;
        }
        Long instanceId = getBizService().getFlowInstanceId(biz);
        return instanceId != null && getFlowEngineService().checkInstanceReadPermission(instanceId);
    }
}
