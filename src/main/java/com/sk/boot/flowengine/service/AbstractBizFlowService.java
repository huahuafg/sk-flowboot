package com.sk.boot.flowengine.service;

import com.sk.boot.flowengine.model.dto.FlowActionDTO;
import com.sk.boot.flowengine.model.dto.FlowApproveDTO;
import com.sk.boot.flowengine.model.event.FlowStatusEvent;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.sse.SseService;
import com.sk.boot.support.sse.constant.SseTopics;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.DeptService;
import com.sk.boot.system.service.UserService;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.entity.Instance;
import org.dromara.warm.flow.core.enums.SkipType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * 业务流程公共抽象父类，封装常用审批动作与流程终态回写业务状态逻辑。
 *
 *  <p>封装 "7 个审批动作 + 流程终态回写业务状态" 的通用逻辑，
 *  新业务 Service 只需继承并实现 5 个抽象方法即可，无需复制粘贴。
 *
 *  <h3>新业务接入步骤（5 步）：</h3>
 *  <ol>
 *    <li>业务实体类 T 必须有 flowInstanceId 字段（存储 warm-flow 实例 ID）</li>
 *    <li>继承 {@code AbstractBizFlowService<T>} 并注入业务 Mapper</li>
 *    <li>实现 5 个抽象方法（见下方抽象方法注释）</li>
 *    <li>Controller 层直接调用父类提供的 approve/revoke/... 等方法</li>
 *    <li>前端 bizApprovalRegistry.ts 中注册对应 7 个 API</li>
 *  </ol>
 *
 *  <h3>业务状态映射（warm-flow flow_status → 业务 status）：</h3>
 *  <pre>
 *    2 审批通过 / 8 已完成  →  STATUS_APPROVED (2)
 *    3 已驳回   / 9 已退回  →  STATUS_REJECTED (3)
 *    4 终止                 →  STATUS_TERMINATED (5)
 *    5 作废 / 6 撤销        →  STATUS_REVOKED (4)
 *  </pre>
 *  若业务使用不同状态值，可覆盖 {@link #mapFlowStatusToBizStatus(int)} 重定义映射。
 *
 * @param <T> 业务单据实体类型（如 LeaveRequest）
 * @author sk
 */
@Slf4j
public abstract class AbstractBizFlowService<T> {

    /* ==================== 标准业务状态常量（子类可直接使用或自定义） ==================== */
    protected static final int STATUS_DRAFT       = 0;   // 草稿
    protected static final int STATUS_APPROVING   = 1;   // 审批中
    protected static final int STATUS_APPROVED    = 2;   // 已通过
    protected static final int STATUS_REJECTED    = 3;   // 已驳回
    protected static final int STATUS_REVOKED     = 4;   // 已撤销
    protected static final int STATUS_TERMINATED  = 5;   // 已终止

    protected final FlowTaskFacade flowTaskFacade;

    /** 通用同步服务（可选：用于按业务主表动态解析流程编码，null 则回退 getFlowCode()）*/
    protected final FlowBizSyncService flowBizSyncService;

    /** SSE 推送服务（可选：子类构造传入，null 则不推送）*/
    protected final SseService sseService;
    protected final UserService userService;
    protected final DeptService deptService;

    /**
     * 构造函数（兼容：不带 SSE 的场景，SSE 传 null 即可）
     */
    protected AbstractBizFlowService(FlowTaskFacade flowTaskFacade) {
        this(flowTaskFacade, null, null, null, null);
    }

    /**
     * 完整构造函数（推荐：启用流程编码解析、SSE 通知、用户显示名解析）
     */
    protected AbstractBizFlowService(FlowTaskFacade flowTaskFacade,
                                     FlowBizSyncService flowBizSyncService,
                                     SseService sseService,
                                     UserService userService,
                                     DeptService deptService) {
        this.flowTaskFacade = flowTaskFacade;
        this.flowBizSyncService = flowBizSyncService;
        this.sseService = sseService;
        this.userService = userService;
        this.deptService = deptService;
    }

    /* ==================== 子类必须实现的 5 个抽象方法 ==================== */

    /**
     * 根据流程实例 ID 查询业务单据
     * @param flowInstanceId warm-flow 流程实例 ID
     * @return 业务单据实体，查不到返回 null
     */
    protected abstract T getBizByFlowInstanceId(Long flowInstanceId);

    /**
     * 根据业务主键 ID 查询业务单据
     * @param bizId 业务主键
     * @return 业务单据实体，查不到返回 null
     */
    protected abstract T getBizById(Long bizId);

    /**
     * 从业务单据中取出关联的流程实例 ID
     * @param biz 业务单据
     * @return flowInstanceId，可能为 null
     */
    protected abstract Long extractFlowInstanceId(T biz);

    /**
     * 从业务单据中取出申请人用户名（用于单据读取/草稿修改的归属权防越权校验）。
     * 子类可覆盖返回实际申请人用户名；默认返回 {@code null}（仅走流程实例可见性校验）。
     */
    protected String extractOwnerUsername(T biz) {
        return null;
    }

    /**
     * 校验业务主键 bizId 与传入的 instanceId / taskId 是否一致（防止跨单据越权篡改状态）
     */
    public boolean verifyBizInstanceBinding(Long bizId, Long taskId, Long instanceId) {
        if (bizId == null) {
            return false;
        }
        T biz = getBizById(bizId);
        if (biz == null) {
            return false;
        }
        Long bizInstanceId = extractFlowInstanceId(biz);
        if (bizInstanceId == null) {
            return false;
        }
        if (instanceId != null && !bizInstanceId.equals(instanceId)) {
            log.warn("[{}] bizId={} 绑定实例 {} 与请求 instanceId={} 不匹配", getFlowCode(), bizId, bizInstanceId, instanceId);
            return false;
        }
        if (taskId != null) {
            org.dromara.warm.flow.core.entity.Task task = FlowEngine.taskService().getById(taskId);
            if (task != null && task.getInstanceId() != null && !bizInstanceId.equals(task.getInstanceId())) {
                log.warn("[{}] bizId={} 绑定实例 {} 与任务 taskId={} 所属实例 {} 不匹配",
                        getFlowCode(), bizId, bizInstanceId, taskId, task.getInstanceId());
                return false;
            }
        }
        return true;
    }

    /**
     * 判断当前登录用户是否为该业务单据的归属人
     */
    public boolean isOwner(T biz) {
        if (biz == null) {
            return false;
        }
        String owner = extractOwnerUsername(biz);
        String currentUsername = SecurityUtils.getUsername();
        return StringUtils.hasText(owner) && owner.equals(currentUsername);
    }

    /**
     * 供 SPI 回调按流程实例状态同步业务状态（统一映射口径）
     */
    public void syncStatusFromFlowStatus(Long bizId, Long flowInstanceId, int flowStatus, String message) {
        int bizStatus = mapFlowStatusToBizStatus(flowStatus);
        if (bizStatus < 0 || bizId == null) {
            return;
        }
        updateBizStatus(bizId, bizStatus, message);
        log.info("[{}] SPI回调同步业务状态 bizId={}, flowStatus={} → bizStatus={}", getFlowCode(), bizId, flowStatus, bizStatus);
        publishFlowStatusEvent(bizId, bizStatus, message, flowInstanceId, flowStatus);
    }

    /**
     * 更新业务单据状态 + 结果消息（建议：只更新 status / resultMessage 两个字段）
     * @param bizId    业务主键 ID
     * @param status   新状态（使用 STATUS_* 常量或业务自定义）
     * @param message  结果消息（审批意见等），可能为 null
     */
    protected abstract void updateBizStatus(Long bizId, int status, String message);

    /**
     * 返回当前业务的流程编码（flowCode），用于日志与 SSE 事件的业务标识（稳定业务 key，如 "leave"）
     */
    protected abstract String getFlowCode();

    /**
     * 返回业务主表名（如 "biz_leave_request"），用于从绑定配置（workflow_form）
     * 动态解析真实的流程定义编码（设计器取号生成，随定义重建而变）
     */
    protected abstract String getBizMainTable();

    /**
     * 解析发起流程应使用的真实流程定义编码（无业务上下文版本）。
     * <p>三级规则：精确绑定 → 唯一绑定（一表一流程，缺省零配置）→ 多条绑定时抛异常拒绝猜测。
     * <p>查不到任何绑定时回退 {@link #getFlowCode()}（旧式固定编码，兼容历史）。
     * <p>一表多流程的业务请覆盖 {@link #resolveFlowCode(Object)} 拿业务数据路由。
     */
    protected String resolveFlowCode() {
        return resolveFlowCode(null);
    }

    /**
     * 解析发起流程应使用的真实流程定义编码（可拿业务单据数据做路由）。
     * <p>一表多流程时（如报销小额/大额分流），覆盖此方法：
     * <pre>{@code
     * @Override
     * protected String resolveFlowCode(Reimbursement biz) {
     *     return resolveByBizType(biz.getTotalAmount().doubleValue() > 100000
     *             ? "reimbursement_major" : "reimbursement_minor");
     * }
     * }</pre>
     *
     * @param biz 业务单据实体（可能为 null，如无上下文的调用）
     */
    protected String resolveFlowCode(T biz) {
        if (flowBizSyncService != null) {
            String code = flowBizSyncService.resolveFlowCodeByMainTable(getBizMainTable(), null);
            if (StringUtils.hasText(code)) return code;
        }
        return getFlowCode();
    }

    /**
     * 便捷方法：按业务主表 + 业务类型标识精确解析流程编码（一表多流程路由用）。
     * 未配置对应绑定或配置多条无法区分时抛出带指引的异常。
     */
    protected String resolveByBizType(String bizType) {
        String code = flowBizSyncService == null ? null
                : flowBizSyncService.resolveFlowCodeByMainTable(getBizMainTable(), bizType);
        if (!StringUtils.hasText(code)) {
            throw new IllegalStateException(String.format(
                    "业务表 %s 未绑定 biz_type='%s' 的流程，请检查设计器「绑定表单」的业务类型标识配置",
                    getBizMainTable(), bizType));
        }
        return code;
    }

    /* ==================== 可选覆盖：流程状态 → 业务状态映射 ==================== */

    /**
     * warm-flow flow_status → 业务状态映射
     * <p>默认映射：见类注释。子类若使用不同状态枚举，覆盖此方法即可。
     *
     * @param flowStatus 解析后的 warm-flow 状态整数
     * @return 对应的业务状态，若仍在进行中返回 -1（表示不回写）
     */
    protected int mapFlowStatusToBizStatus(int flowStatus) {
        switch (flowStatus) {
            case 2:
            case 8:  return STATUS_APPROVED;
            case 3:
            case 9:  return STATUS_REJECTED;
            case 4:  return STATUS_TERMINATED;
            case 5:
            case 6:  return STATUS_REVOKED;
            default: return -1; // 非终态，不回写
        }
    }

    /* ==================== 7 个审批动作（子类直接复用，Controller 调用这些方法） ==================== */

    /**
     * 审批操作（通过 / 驳回 — 由 dto.getSkipType() 决定）
     *
     * <p>逻辑：驳回 → 直接标记 STATUS_REJECTED；否则 → 按 flow_status 同步终态。
     */
    @Transactional(rollbackFor = Exception.class)
    public void approve(FlowApproveDTO dto, Long bizId) {
        flowTaskFacade.approve(dto);
        if (isRejectType(dto.getSkipType())) {
            // 仅当流程确实进入退回/终态时同步状态；若退回到前置节点继续审批则保持审批中或按引擎实际状态同步
            syncBizStatusByFlowInstance(bizId, dto.getMessage(), dto.getInstanceId());
            log.info("[{}] 执行驳回动作 bizId={}", getFlowCode(), bizId);
            return;
        }
        syncBizStatusByFlowInstance(bizId, dto.getMessage(), dto.getInstanceId());
    }

    /**
     * 驳回至指定节点 → 按流程实例最新状态同步
     */
    @Transactional(rollbackFor = Exception.class)
    public void revoke(FlowActionDTO dto, Long bizId) {
        flowTaskFacade.revoke(dto);
        syncBizStatusByFlowInstance(bizId, dto.getMessage(), dto.getInstanceId());
        log.info("[{}] 驳回至指定节点 bizId={}, nodeCode={}", getFlowCode(), bizId, dto.getNodeCode());
    }

    /**
     * 终止流程 → 业务状态 STATUS_TERMINATED
     */
    @Transactional(rollbackFor = Exception.class)
    public void terminate(FlowActionDTO dto, Long bizId) {
        boolean terminated = flowTaskFacade.terminate(dto);
        if (!terminated) {
            throw new IllegalStateException("终止流程失败，可能流程已结束或非激活状态");
        }
        updateBizStatus(bizId, STATUS_TERMINATED, dto.getMessage());
        log.info("[{}] 终止流程 bizId={}", getFlowCode(), bizId);
    }

    /**
     * 转办（流程仍在进行，不改业务状态）
     */
    @Transactional(rollbackFor = Exception.class)
    public void transfer(FlowApproveDTO dto, Long bizId) {
        flowTaskFacade.transfer(dto);
        log.info("[{}] 转办 bizId={}, nextHandler={}", getFlowCode(), bizId, dto.getNextHandler());
    }

    /**
     * 委派（流程仍在进行，不改业务状态）
     */
    @Transactional(rollbackFor = Exception.class)
    public void delegate(FlowApproveDTO dto, Long bizId) {
        flowTaskFacade.depute(dto);
        log.info("[{}] 委派 bizId={}, nextHandler={}", getFlowCode(), bizId, dto.getNextHandler());
    }

    /**
     * 加签（流程仍在进行，不改业务状态）
     */
    @Transactional(rollbackFor = Exception.class)
    public void addSign(FlowApproveDTO dto, Long bizId) {
        flowTaskFacade.addSign(dto);
        log.info("[{}] 加签 bizId={}, addHandlers={}", getFlowCode(), bizId, dto.getAddHandlers());
    }

    /**
     * 减签（流程仍在进行，不改业务状态）
     */
    @Transactional(rollbackFor = Exception.class)
    public void reduction(FlowApproveDTO dto, Long bizId) {
        flowTaskFacade.reduction(dto);
        log.info("[{}] 减签 bizId={}, reductionHandlers={}", getFlowCode(), bizId, dto.getReductionHandlers());
    }

    /* ==================== 对外公共查询包装（Controller 基类使用） ==================== */

    /** 按业务主键查询（含老数据显示名回填等子类逻辑） */
    public T getById(Long bizId) {
        return getBizById(bizId);
    }

    /** 按流程实例 ID 查询业务单据（审批详情页使用） */
    public T getByInstanceId(Long flowInstanceId) {
        return getBizByFlowInstanceId(flowInstanceId);
    }

    /** 获取业务单据关联的流程实例 ID（供 Controller 基类权限校验使用） */
    public Long getFlowInstanceId(T biz) {
        return extractFlowInstanceId(biz);
    }

    /* ==================== 核心：按 flow_instance.flow_status 同步业务终态 ==================== */

    /**
     * 根据流程实例状态同步业务单据状态。
     * 仅当流程到达终态（通过/驳回/撤销/终止/作废/已完成/已退回）时才会回写。
     *
     * @param bizId            业务主键 ID
     * @param message          结果消息（审批意见）
     * @param flowInstanceId   流程实例 ID，若为 null 则通过 bizId 查询业务实体获取
     */
    protected void syncBizStatusByFlowInstance(Long bizId, String message, Long flowInstanceId) {
        if (bizId == null) {
            log.warn("[{}] syncBizStatusByFlowInstance: bizId 为空，跳过", getFlowCode());
            return;
        }
        if (flowInstanceId == null) {
            T biz = getBizById(bizId);
            if (biz == null) {
                log.warn("[{}] syncBizStatusByFlowInstance: 业务单据不存在 bizId={}", getFlowCode(), bizId);
                return;
            }
            flowInstanceId = extractFlowInstanceId(biz);
        }
        if (flowInstanceId == null) {
            log.warn("[{}] syncBizStatusByFlowInstance: flowInstanceId 为空 bizId={}", getFlowCode(), bizId);
            return;
        }

        Instance inst = FlowEngine.insService().getById(flowInstanceId);
        if (inst == null || inst.getFlowStatus() == null) {
            log.warn("[{}] syncBizStatusByFlowInstance: 流程实例不存在或状态为空 instanceId={}", getFlowCode(), flowInstanceId);
            return;
        }
        int fs;
        try {
            fs = Integer.parseInt(inst.getFlowStatus());
        } catch (NumberFormatException e) {
            log.warn("[{}] syncBizStatusByFlowInstance: flowStatus 无法解析 instanceId={}, flowStatus={}",
                    getFlowCode(), flowInstanceId, inst.getFlowStatus());
            return;
        }

        int bizStatus = mapFlowStatusToBizStatus(fs);
        if (bizStatus < 0) {
            // 非终态 → 不回写
            log.debug("[{}] 流程仍在审批中 bizId={}, flowStatus={}", getFlowCode(), bizId, fs);
            return;
        }
        updateBizStatus(bizId, bizStatus, message);
        log.info("[{}] 同步业务状态 bizId={}, flowStatus={} → bizStatus={}", getFlowCode(), bizId, fs, bizStatus);

        // P3: 发送 SSE 通知给发起人
        publishFlowStatusEvent(bizId, bizStatus, message, flowInstanceId, fs);
    }

    /* ==================== P3: 流程终态 → SSE 通知发起人 ==================== */

    /**
     * 发布流程状态变更 SSE 事件给发起人。
     * 若 sseService 为 null 或未找到发起人，则静默跳过。
     */
    private void publishFlowStatusEvent(Long bizId, int bizStatus, String message, Long flowInstanceId, int flowStatus) {
        if (sseService == null || flowInstanceId == null) return;
        try {
            Instance inst = FlowEngine.insService().getById(flowInstanceId);
            if (inst == null) return;

            // 构造事件
            String actionType = bizStatusToActionType(bizStatus);
            String actionText = bizStatusToActionText(bizStatus);
            String operatorName = resolveCurrentUserDisplayName();

            FlowStatusEvent event = FlowStatusEvent.builder()
                    .flowCode(getFlowCode())
                    .flowName(inst.getFlowName())
                    .instanceId(String.valueOf(flowInstanceId))
                    .businessId(String.valueOf(bizId))
                    .businessLabel(buildBusinessLabel(bizId))
                    .actionType(actionType)
                    .actionText(actionText)
                    .operatorName(operatorName)
                    .message(message)
                    .timestamp(System.currentTimeMillis())
                    .build();

            // 推送给发起人（createBy 可能存的是用户名）
            String initiator = inst.getCreateBy();
            if (StringUtils.hasText(initiator)) {
                sseService.sendToUser(initiator, SseTopics.FLOW_STATUS, event);
                log.info("[{}] 已推送 SSE 流程状态通知给发起人 {}: bizId={}, action={}",
                        getFlowCode(), initiator, bizId, actionType);
            }
        } catch (Exception e) {
            log.warn("[{}] 发送流程状态 SSE 通知失败 bizId={}", getFlowCode(), bizId, e);
        }
    }

    /** bizStatus → 动作类型英文常量 */
    private String bizStatusToActionType(int bizStatus) {
        if (bizStatus == STATUS_APPROVED)   return "APPROVED";
        if (bizStatus == STATUS_REJECTED)   return "REJECTED";
        if (bizStatus == STATUS_TERMINATED) return "TERMINATED";
        if (bizStatus == STATUS_REVOKED)    return "REVOKED";
        return "UNKNOWN";
    }

    /** bizStatus → 动作中文描述（前端提示用） */
    private String bizStatusToActionText(int bizStatus) {
        if (bizStatus == STATUS_APPROVED)   return "审批通过";
        if (bizStatus == STATUS_REJECTED)   return "审批被驳回";
        if (bizStatus == STATUS_TERMINATED) return "流程已终止";
        if (bizStatus == STATUS_REVOKED)    return "流程已撤销";
        return "流程状态变更";
    }

    /**
     * 业务标签（子类可覆盖），如 "请假单 #12"
     * 默认返回 "流程 #bizId"
     */
    protected String buildBusinessLabel(Long bizId) {
        return "流程 #" + bizId;
    }

    /**
     * 获取当前操作人的显示名（部门-姓名），用于 SSE 事件展示。
     * 解析失败则回退到登录名。
     */
    protected String resolveCurrentUserDisplayName() {
        if (userService == null) {
            try { return SecurityUtils.getUsername(); } catch (Exception e) { return "系统"; }
        }
        try {
            Long userId = SecurityUtils.getUserId();
            if (userId == null) return SecurityUtils.getUsername();
            SysUser user = userService.getById(userId);
            if (user == null) return SecurityUtils.getUsername();
            String name = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
            if (user.getDeptId() != null && deptService != null) {
                com.sk.boot.system.model.entity.Dept dept = deptService.getById(user.getDeptId());
                if (dept != null && StringUtils.hasText(dept.getName())) {
                    return dept.getName() + "-" + name;
                }
            }
            return name;
        } catch (Exception e) {
            log.warn("resolveCurrentUserDisplayName 解析失败", e);
            try { return SecurityUtils.getUsername(); } catch (Exception ex) { return "系统"; }
        }
    }

    /* ==================== 工具方法 ==================== */

    /**
     * 是否为驳回类型（SkipType.REJECT 或文本命中 "驳回/退回/back/reject"）
     */
    protected boolean isRejectType(SkipType skipType) {
        if (skipType == null) return false;
        if (SkipType.REJECT.equals(skipType)) return true;
        String key = skipType.getKey();
        if (key == null) return false;
        String s = key.toLowerCase(Locale.ROOT);
        return s.contains("reject") || s.contains("back");
    }
}
