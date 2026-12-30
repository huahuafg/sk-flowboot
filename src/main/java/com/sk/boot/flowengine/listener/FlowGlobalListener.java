package com.sk.boot.flowengine.listener;

import com.sk.boot.flowengine.handler.DynamicHandlerResolver;
import com.sk.boot.flowengine.service.CarbonCopyService;
import com.sk.boot.flowengine.service.FlowBizSyncService;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.entity.Definition;
import org.dromara.warm.flow.core.entity.Instance;
import org.dromara.warm.flow.core.entity.Node;
import org.dromara.warm.flow.core.entity.Task;
import org.dromara.warm.flow.core.handler.PermissionHandler;
import org.dromara.warm.flow.core.listener.GlobalListener;
import org.dromara.warm.flow.core.listener.ListenerVariable;
import org.dromara.warm.flow.core.utils.StringUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 流程全局监听器
 *
 * <p>在任务分配（assignment）时读取节点扩展属性 {@code ext}：
 * <ul>
 *     <li>{@code users1}：抄送人 → 写入抄送记录表</li>
 * </ul>
 *
 * <p>通用业务表同步（按「绑定表单」配置回写，见 {@link FlowBizSyncService}）：
 * <ul>
 *     <li>assignment：写实例ID + 状态=审批中（幂等）</li>
 *     <li>finish：流程到达终态（通过/终止/作废/退回等）时写终态状态 + 审批结果</li>
 * </ul>
 *
 * <p>配置于 {@code application.yml} 的 {@code warm-flow.global-listener-path}。
 *
 * @author sk
 */
@Slf4j
@Component
public class FlowGlobalListener implements GlobalListener {

    /** 非终态状态码：待提交(0)/审批中(1)/重启(12)/暂存(13)，这些不触发终态回写 */
    private static final Set<String> NON_TERMINAL = Set.of("0", "1", "12", "13");

    @Override
    public void assignment(ListenerVariable variable) {
        if (variable == null) {
            return;
        }
        try {
            Node node = variable.getNode();
            if (node == null) {
                return;
            }
            Map<String, String> ext = FlowEngine.nodeService().getExt(node);
            if (ext != null && !ext.isEmpty()) {
                // 处理抄送：读取 users1 扩展属性
                String ccUsers = ext.get("users1");
                if (StringUtils.isNotEmpty(ccUsers)) {
                    handleCarbonCopy(variable, ccUsers);
                }
                log.debug("[GlobalListener] 节点={} 扩展属性={}", node.getNodeCode(), ext);
            }

            // 通用业务表同步：实例ID + 状态=审批中（幂等）
            syncBiz(variable, false);
        } catch (Exception e) {
            log.error("[GlobalListener] 任务分配监听异常", e);
        }
    }

    @Override
    public void finish(ListenerVariable variable) {
        if (variable == null) {
            return;
        }
        try {
            syncBiz(variable, true);
        } catch (Exception e) {
            log.error("[GlobalListener] 任务完成监听异常", e);
        }
    }

    /**
     * 通用业务表同步
     *
     * @param finished true=finish 钩子（仅终态回写终态+审批意见）；false=assignment 钩子（写实例ID+审批中）
     */
    private void syncBiz(ListenerVariable variable, boolean finished) {
        try {
            Instance instance = variable.getInstance();
            Definition definition = variable.getDefinition();
            if (instance == null || definition == null) {
                return;
            }
            FlowBizSyncService syncService = org.dromara.warm.flow.core.invoker.FrameInvoker.getBean(FlowBizSyncService.class);
            if (syncService == null) {
                return;
            }
            String flowCode = definition.getFlowCode();
            if (finished) {
                String status = instance.getFlowStatus();
                if (StringUtils.isEmpty(status)) {
                    // 兜底：从库中重读实例状态（防止监听时序导致内存对象状态滞后）
                    Instance dbIns = FlowEngine.insService().getById(instance.getId());
                    status = dbIns != null ? dbIns.getFlowStatus() : null;
                }
                // 仅终态回写，避免中间审批覆盖结果列
                if (status == null || NON_TERMINAL.contains(status)) {
                    return;
                }
                String message = variable.getFlowParams() != null ? variable.getFlowParams().getMessage() : null;
                syncService.syncFinished(flowCode, instance, message);
                // 桥接统一消息中心：发布 FLOW_COMPLETED 领域事件通知流程发起人
                com.sk.boot.flowengine.service.FlowMessageService flowMessageService =
                        org.dromara.warm.flow.core.invoker.FrameInvoker.getBean(com.sk.boot.flowengine.service.FlowMessageService.class);
                if (flowMessageService != null) {
                    flowMessageService.notifyFlowCompleted(flowCode, instance, status, message);
                }
            } else {
                syncService.syncRunning(flowCode, instance);
            }
        } catch (Exception e) {
            log.error("[GlobalListener] 通用业务表同步异常（忽略）", e);
        }
    }

    /**
     * 处理抄送逻辑
     */
    private void handleCarbonCopy(ListenerVariable variable, String ccUsers) {
        try {
            CarbonCopyService carbonCopyService = org.dromara.warm.flow.core.invoker.FrameInvoker.getBean(CarbonCopyService.class);
            if (carbonCopyService == null) {
                log.warn("[GlobalListener] CarbonCopyService 未注册，跳过抄送");
                return;
            }

            Task task = variable.getTask();
            Instance instance = variable.getInstance();
            Definition definition = variable.getDefinition();

            String flowCode = definition != null ? definition.getFlowCode() : "";
            String businessId = instance != null ? instance.getBusinessId() : "";
            Long instanceId = instance != null ? instance.getId() : null;
            Long taskId = task != null ? task.getId() : null;
            String nodeCode = variable.getNode() != null ? variable.getNode().getNodeCode() : "";
            String nodeName = variable.getNode() != null ? variable.getNode().getNodeName() : "";

            String resolvedCcUsers = resolveCarbonCopyUsers(ccUsers, instance, variable.getVariable());
            if (StringUtils.isEmpty(resolvedCcUsers)) {
                log.debug("[GlobalListener] 节点={} 抄送规则 {} 未匹配到具体用户，跳过抄送", nodeCode, ccUsers);
                return;
            }
            carbonCopyService.save(instanceId, taskId, nodeCode, nodeName, flowCode, businessId, resolvedCcUsers);
        } catch (Exception e) {
            log.error("[GlobalListener] 抄送处理异常", e);
        }
    }

    /**
     * 将抄送配置（支持 user:/role:/dept:/dyn:/dept_role: 及 @@/, 多选组合）统一展开为 user:{id} 逗号串，
     * 确保「抄送给我的」FIND_IN_SET 精确命中且实例详情读取权限同步生效。
     */
    private String resolveCarbonCopyUsers(String ccUsers, Instance instance, Map<String, Object> listenerVars) {
        DynamicHandlerResolver resolver = org.dromara.warm.flow.core.invoker.FrameInvoker.getBean(DynamicHandlerResolver.class);
        if (resolver == null) {
            return ccUsers;
        }
        List<String> flags = resolver.splitPermissionFlags(ccUsers);
        if (flags.isEmpty()) {
            return "";
        }
        Map<String, Object> vars = resolver.enrichInstanceVariables(instance, listenerVars);
        List<String> expanded = new ArrayList<>();
        for (String flag : flags) {
            if (resolver.isDynamicOrComposite(flag)) {
                expanded.addAll(resolver.resolveExpression(flag, vars));
            } else {
                expanded.add(flag);
            }
        }
        PermissionHandler permHandler = FlowEngine.permissionHandler();
        List<String> converted = permHandler != null ? permHandler.convertPermissions(expanded) : expanded;
        if (converted == null || converted.isEmpty()) {
            return "";
        }
        return converted.stream()
                .filter(StringUtils::isNotEmpty)
                .distinct()
                .collect(Collectors.joining(","));
    }
}
