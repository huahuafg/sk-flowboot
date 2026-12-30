package com.sk.boot.biz.leave.listener;

import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.entity.Node;
import org.dromara.warm.flow.core.entity.Task;
import org.dromara.warm.flow.core.listener.Listener;
import org.dromara.warm.flow.core.listener.ListenerVariable;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 请假流程节点级监听器（独立业务模块）
 *
 * @author sk
 */
@Slf4j
@Component
public class LeaveNodeListener implements Listener {

    @Override
    public void notify(ListenerVariable variable) {
        if (variable == null || variable.getNode() == null) {
            return;
        }
        try {
            Node node = variable.getNode();
            Task task = variable.getTask();
            Map<String, Object> flowVariable = variable.getVariable();

            switch (node.getListenerType() == null ? "" : node.getListenerType()) {
                case LISTENER_ASSIGNMENT -> handleAssignment(variable, node, task);
                case LISTENER_FINISH -> handleFinish(node, task);
                default -> handleCommon(node, task, flowVariable);
            }
        } catch (Exception e) {
            log.error("[LeaveNodeListener] 节点监听异常", e);
        }
    }

    private void handleAssignment(ListenerVariable variable, Node node, Task task) {
        log.info("[节点监听:任务分配] 节点={}({}), 任务={}, 办理人={}, 扩展属性={}",
                node.getNodeName(), node.getNodeCode(),
                task != null ? task.getId() : "-",
                variable.getInstance() != null ? variable.getInstance().getCreateBy() : "-",
                node.getExt());
    }

    private void handleFinish(Node node, Task task) {
        log.info("[节点监听:任务完成] 节点={}({}) 已完成，任务={}",
                node.getNodeName(), node.getNodeCode(),
                task != null ? task.getId() : "-");
    }

    private void handleCommon(Node node, Task task, Map<String, Object> flowVariable) {
        log.debug("[节点监听] 节点={}({}) 触发，任务={}, 流程变量={}",
                node.getNodeName(), node.getNodeCode(),
                task != null ? task.getId() : "-", flowVariable);
    }
}
