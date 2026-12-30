package com.sk.boot.flowengine.task;

import com.sk.boot.flowengine.handler.DynamicHandlerResolver;
import com.sk.boot.flowengine.model.event.FlowStatusEvent;
import com.sk.boot.flowengine.service.FlowMessageService;
import com.sk.boot.support.sse.SseService;
import com.sk.boot.support.sse.constant.SseTopics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.dto.FlowParams;
import org.dromara.warm.flow.core.entity.Instance;
import org.dromara.warm.flow.core.entity.Node;
import org.dromara.warm.flow.core.entity.Task;
import org.dromara.warm.flow.core.enums.SkipType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 流程超时自动审批定时任务
 *
 * <p>扫描处于"审批中"的实例下的待办任务，读取对应节点扩展属性 {@code ext}：
 * <ul>
 *     <li>{@code autoApproval}：超时时长（单位：小时）；</li>
 *     <li>{@code autoApproval_skipType}：超时后执行的动作（PASS/REJECT/NONE），缺省 PASS。</li>
 * </ul>
 * 当任务创建时间超过配置的时长后，自动以指定动作跳过该节点，实现"超时自动审批"。
 *
 * <p>节点扩展属性由 {@code NodeExtServiceImpl} 设计与解析。
 * 默认每 5 分钟执行一次，可通过 {@code flow.timeout-scan.cron} 覆盖。
 *
 * @author sk
 *
 * <p><b>生效粒度（按节点，默认开启扫描）：</b>
 * 扫描动作每 5 分钟执行一次，但真正做"超时自动审批"的前提是——<b>该任务对应节点的扩展属性显式配置了
 * {@code autoApproval > 0}（小时数）</b>。未配置该字段的节点会直接跳过，不会自动审批。
 *
 * <p><b>启动总开关（可选）：</b>如需完全禁用扫描（例如压测/调试），在 application.yml 显式关闭：
 * <pre>
 * flow:
 *   timeout-scan:
 *     enabled: false              # 总开关（默认 true，开启扫描）
 *     cron: "0 0/5 * * * ?"      # 扫描周期，可选，缺省 5 分钟
 * </pre>
 * 默认 {@code enabled=true}，由 {@link ConditionalOnProperty#matchIfMissing()} = true 保证。
 *
 * @see ConditionalOnProperty
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "flow.timeout-scan",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class FlowTimeoutAutoApproveTask {

    /** SSE 推送服务（超时自动审批后通知发起人） */
    private final SseService sseService;
    private final FlowMessageService flowMessageService;
    private final StringRedisTemplate stringRedisTemplate;
    private final DynamicHandlerResolver dynamicHandlerResolver;

    private static final String SCAN_LOCK_KEY = "flow:lock:timeout-scan";
    private static final Duration SCAN_LOCK_TTL = Duration.ofMinutes(4);

    /** 节点扩展属性 key：超时时长（小时） */
    private static final String EXT_TIMEOUT_HOURS = "autoApproval";

    /** 节点扩展属性 key：超时后动作 */
    private static final String EXT_TIMEOUT_SKIP_TYPE = "autoApproval_skipType";

    /** 默认扫描周期：每 5 分钟 */
    private static final String DEFAULT_CRON = "0 0/5 * * * ?";

    /** 审批中状态 */
    private static final String FLOW_STATUS_APPROVING = "1";

    /**
     * 定时扫描超时任务并自动审批。
     *
     * <p>注意：Bean 本身受 {@code @ConditionalOnProperty(flow.timeout-scan.enabled=true)} 控制，
     * 未开启时此方法根本不会被调度注册。
     */
    @Scheduled(cron = "${flow.timeout-scan.cron:" + DEFAULT_CRON + "}")
    public void scan() {
        // 多节点部署防重入分布式锁
        Boolean acquired = Boolean.TRUE;
        if (stringRedisTemplate != null) {
            try {
                acquired = stringRedisTemplate.opsForValue().setIfAbsent(SCAN_LOCK_KEY, "1", SCAN_LOCK_TTL);
            } catch (Exception e) {
                log.warn("[超时审批] 获取分布式锁异常，跳过本轮扫描: {}", e.getMessage());
                return;
            }
        }
        if (!Boolean.TRUE.equals(acquired)) {
            log.debug("[超时审批] 已有其他节点正在执行扫描，跳过本轮。");
            return;
        }
        try {
            doScan();
        } finally {
            if (stringRedisTemplate != null) {
                try {
                    stringRedisTemplate.delete(SCAN_LOCK_KEY);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void doScan() {
        log.debug("[超时审批] 扫描开始：检查所有审批中实例的超时节点 autoApproval 配置...");
        // 直接按 flow_status='审批中' 在 DB 层过滤，避免把已终态的大量历史实例拉到 JVM 再过滤
        Instance queryTpl = FlowEngine.newIns();
        queryTpl.setFlowStatus(FLOW_STATUS_APPROVING);
        List<Instance> instances = FlowEngine.insService().list(queryTpl);
        if (instances == null || instances.isEmpty()) {
            log.debug("[超时审批] 无审批中实例，跳过。");
            return;
        }
        Date now = new Date();
        int approvingCnt = instances.size();
        int processedCnt = 0;
        int skippedNoExt = 0;
        int skippedNotTimeout = 0;
        for (Instance instance : instances) {
            if (instance == null) {
                continue;
            }
            try {
                // processInstance 内部会统计两类跳过原因，累加返回
                int[] counters = processInstance(instance, now);
                processedCnt += counters[0];
                skippedNoExt += counters[1];
                skippedNotTimeout += counters[2];
            } catch (Exception e) {
                log.error("[超时审批] 处理实例={} 异常", instance.getId(), e);
            }
        }
        log.info("[超时审批] 扫描结束：审批中实例 {} 个，触发自动审批 {} 个；跳过（未配置字段/未超时）= {} / {}",
                approvingCnt, processedCnt, skippedNoExt, skippedNotTimeout);
    }

    /**
     * 处理单个实例下的待办任务。
     *
     * @return int[3] = {触发自动审批的任务数, 未配置 autoApproval 跳过数, 配置了但未超时跳过数}
     */
    private int[] processInstance(Instance instance, Date now) {
        int processed = 0;
        int skippedNoExt = 0;
        int skippedNotTimeout = 0;

        List<Task> tasks = FlowEngine.taskService().getByInsId(instance.getId());
        if (tasks == null || tasks.isEmpty()) {
            return new int[]{0, 0, 0};
        }
        // 节点编码 -> 节点（含 ext）
        Map<String, Node> nodeMap = loadNodeExt(instance.getDefinitionId(), tasks);

        for (Task task : tasks) {
            Node node = nodeMap.get(task.getNodeCode());
            if (node == null) {
                skippedNoExt++;
                continue;
            }
            Map<String, String> ext = FlowEngine.nodeService().getExt(node);
            String hoursStr = ext == null ? null : ext.get(EXT_TIMEOUT_HOURS);
            if (!StringUtils.hasText(hoursStr)) {
                skippedNoExt++;
                continue;
            }
            double hours;
            try {
                // 支持小数小时（如 0.5 / 2.5）
                hours = Double.parseDouble(hoursStr.trim());
            } catch (NumberFormatException e) {
                skippedNoExt++;
                continue;
            }
            if (hours <= 0) {
                skippedNoExt++;
                continue;
            }
            // 超时判定：createTime + hours <= now
            Date createTime = task.getCreateTime();
            if (createTime == null || !isTimeout(createTime, hours, now)) {
                skippedNotTimeout++;
                continue;
            }
            autoApprove(instance, task, ext.get(EXT_TIMEOUT_SKIP_TYPE));
            processed++;
        }
        return new int[]{processed, skippedNoExt, skippedNotTimeout};
    }

    /**
     * 批量加载任务对应节点的扩展属性。
     */
    private Map<String, Node> loadNodeExt(Long definitionId, List<Task> tasks) {
        List<String> nodeCodes = tasks.stream()
                .map(Task::getNodeCode)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        Map<String, Node> nodeMap = new HashMap<>();
        if (nodeCodes.isEmpty()) {
            return nodeMap;
        }
        List<Node> nodes = FlowEngine.nodeService().getByNodeCodes(nodeCodes, definitionId);
        if (nodes != null) {
            for (Node node : nodes) {
                nodeMap.put(node.getNodeCode(), node);
            }
        }
        return nodeMap;
    }

    /**
     * 判断任务是否超时（支持小数小时）。
     */
    private boolean isTimeout(Date createTime, double hours, Date now) {
        long deadline = (long) (createTime.getTime() + hours * 60.0 * 60.0 * 1000.0);
        return now.getTime() >= deadline;
    }

    /**
     * 以指定动作自动跳过任务。
     *
     * <p><b>关于 FlowParams.ignore(true) 的授权依据（严格前置）：</b>
     * <ol>
     *   <li>调用方已经过节点 ext 的 {@code autoApproval} 存在与正数校验（见 processInstance L91~L103）；</li>
     *   <li>调用方已经过超时时间判定：{@code createTime + hours <= now}（见 processInstance L105~L108）；</li>
     *   <li>本方法在 {@code @Scheduled} 定时线程内执行，handler 固定为 SYSTEM_TIMEOUT，不可能位于 warm-flow 的任务 userList 中，
     *       引擎 checkAuth 必然判负；因此显式 ignore 引擎权限校验，由上述两条业务规则完成前置授权。</li>
     * </ol>
     * 若移除 ignore(true)，warm-flow 的 TaskServiceImpl.checkAuth 将抛
     * "无法跳转到该节点,请检查当前用户是否有权限!"。
     */
    private void autoApprove(Instance instance, Task task, String skipTypeValue) {
        SkipType skipType = resolveSkipType(skipTypeValue);
        FlowParams flowParams = new FlowParams()
                .handler("SYSTEM_TIMEOUT")
                .skipType(String.valueOf(skipType.getKey()))
                .variable(dynamicHandlerResolver != null
                        ? dynamicHandlerResolver.enrichInstanceVariables(instance, null)
                        : (instance != null ? instance.getVariableMap() : null))
                .message("超时自动" + skipType.getValue())
                // 业务授权前置条件已满足，跳过 warm-flow 的用户权限交集校验（定时线程无真实登录用户）
                .ignore(true);
        try {
            Instance updated;
            if (SkipType.REJECT.equals(skipType)) {
                updated = FlowEngine.taskService().rejectLast(task.getId(), flowParams);
            } else {
                updated = FlowEngine.taskService().skip(task.getId(), flowParams);
            }
            log.info("[超时审批] 任务={} 节点={} 超时自动{}", task.getId(), task.getNodeCode(), skipType.getValue());
            if (flowMessageService != null && updated != null) {
                flowMessageService.notifyTodoArrived(updated, "SYSTEM_TIMEOUT", skipType);
            }
            notifyInitiator(instance, skipType, task);
        } catch (Exception e) {
            log.error("[超时审批] 任务={} 自动审批失败", task.getId(), e);
        }
    }

    /** 超时自动审批后，向流程发起人推送 SSE 通知。 */
    private void notifyInitiator(Instance instance, SkipType skipType, Task task) {
        if (sseService == null || instance == null) {
            return;
        }
        try {
            String actionType = SkipType.REJECT.equals(skipType) ? "REJECTED" : "APPROVED";
            String actionText = "超时自动" + (SkipType.REJECT.equals(skipType) ? "退回" : "通过");
            // 流程编码需经 flow_definition 解析（Instance 无 flowCode 字段）
            String flowCode = resolveFlowCode(instance);
            FlowStatusEvent event = FlowStatusEvent.builder()
                    .flowCode(flowCode)
                    .flowName(instance.getFlowName())
                    .instanceId(String.valueOf(instance.getId()))
                    .businessId(instance.getBusinessId() != null ? String.valueOf(instance.getBusinessId()) : null)
                    .businessLabel(null)
                    .actionType(actionType)
                    .actionText(actionText)
                    .operatorName("系统")
                    .message("任务节点「" + (task != null ? task.getNodeName() : instance.getNodeName()) + "」" + actionText)
                    .timestamp(System.currentTimeMillis())
                    .build();
            String initiator = instance.getCreateBy();
            if (StringUtils.hasText(initiator)) {
                sseService.sendToUser(initiator, SseTopics.FLOW_STATUS, event);
                log.info("[超时审批] 已推送 SSE 通知给发起人 {}: instanceId={}, action={}", initiator, instance.getId(), actionType);
            }
        } catch (Exception e) {
            log.warn("[超时审批] 推送 SSE 通知失败 instanceId={}", instance.getId(), e);
        }
    }

    /**
     * 解析流程实例的流程编码（经 flow_definition 查询，Instance 本身无 flowCode 字段）
     */
    private String resolveFlowCode(Instance instance) {
        try {
            if (instance.getDefinitionId() != null) {
                org.dromara.warm.flow.core.entity.Definition def = FlowEngine.defService().getById(instance.getDefinitionId());
                if (def != null && StringUtils.hasText(def.getFlowCode())) {
                    return def.getFlowCode();
                }
            }
        } catch (Exception e) {
            log.warn("[超时审批] 解析流程编码失败 instanceId={}", instance.getId(), e);
        }
        return null;
    }

    /**
     * 解析超时动作，缺省为 PASS（审批通过）。
     */
    private SkipType resolveSkipType(String skipTypeValue) {
        if (StringUtils.hasText(skipTypeValue)) {
            String val = skipTypeValue.trim();
            // 优先按枚举 key（PASS/REJECT/NONE）解析
            SkipType byKey = SkipType.getByKey(val);
            if (byKey != null) {
                return byKey;
            }
            // 兼容按枚举名/中文值解析
            try {
                return SkipType.valueOf(val.toUpperCase());
            } catch (IllegalArgumentException ignored) {
                // 忽略，返回默认
            }
        }
        return SkipType.PASS;
    }
}
