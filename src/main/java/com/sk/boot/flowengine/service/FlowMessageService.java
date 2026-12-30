package com.sk.boot.flowengine.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.flowengine.mapper.FlowMessageMapper;
import com.sk.boot.flowengine.model.entity.FlowMessage;
import com.sk.boot.flowengine.model.event.TodoArrivedEvent;
import com.sk.boot.flowengine.spi.BizFlowHandlerRegistry;
import com.sk.boot.support.message.model.event.DomainMessageEvent;
import com.sk.boot.support.message.service.MessageCenterService;
import com.sk.boot.support.sse.SseService;
import com.sk.boot.support.sse.constant.SseTopics;
import com.sk.boot.system.model.entity.Dept;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.DeptService;
import com.sk.boot.system.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.entity.Definition;
import org.dromara.warm.flow.core.entity.Instance;
import org.dromara.warm.flow.core.entity.Task;
import org.dromara.warm.flow.core.entity.User;
import org.dromara.warm.flow.core.enums.SkipType;
import org.dromara.warm.flow.core.enums.UserType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 流程站内消息服务（平滑兼容旧版 FlowMessage 并桥接统一消息中心 DomainMessageEvent）
 *
 * <p>通用层：任何业务流程在"审批通过"跳转到下一节点后，调用 {@link #notifyTodoArrived}
 * 为下一节点全部待办处理人写入旧版 {@code flow_message} + SSE 推送，同时发布标准
 * {@link DomainMessageEvent}（{@code TODO_ARRIVED}）接入统一消息中心多渠道能力；
 * 流程到达终态时调用 {@link #notifyFlowCompleted} 发布 {@code FLOW_COMPLETED} 领域事件通知发起人。
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlowMessageService {

    private final FlowMessageMapper messageMapper;
    private final SseService sseService;
    private final UserService userService;
    private final DeptService deptService;
    private final ApplicationEventPublisher eventPublisher;
    private final BizFlowHandlerRegistry bizFlowHandlerRegistry;

    /**
     * 审批通过后，为下一节点全部待办处理人发送"有新待办"通知（兼容 FlowMessage + 桥接统一消息中心）。
     */
    public void notifyTodoArrived(Instance instance, String sourceUserId, SkipType skipType) {
        if (instance == null || instance.getId() == null) {
            return;
        }
        if (skipType != SkipType.PASS) {
            return;
        }
        try {
            List<Task> tasks = FlowEngine.taskService().getByInsId(instance.getId());
            if (tasks == null || tasks.isEmpty()) {
                return;
            }
            Set<String> handlerIds = new LinkedHashSet<>();
            String nodeName = "";
            for (Task task : tasks) {
                if (StringUtils.hasText(task.getNodeName())) {
                    nodeName = task.getNodeName();
                }
                List<User> users = FlowEngine.userService().list(
                        FlowEngine.newUser().setAssociated(task.getId()).setType(UserType.APPROVAL.getKey()));
                if (users == null) {
                    continue;
                }
                for (User u : users) {
                    if (u.getProcessedBy() != null && u.getProcessedBy().startsWith("user:")) {
                        handlerIds.add(u.getProcessedBy());
                    }
                }
            }
            if (handlerIds.isEmpty()) {
                log.debug("[消息通知] 下一节点无具体处理人，跳过通知: instanceId={}", instance.getId());
                return;
            }

            String flowCode = resolveFlowCode(instance);
            String flowName = instance.getFlowName();
            String spiTitle = bizFlowHandlerRegistry != null
                    ? bizFlowHandlerRegistry.resolveBizTitle(instance.getId(), instance.getBusinessId()) : null;
            String displayTitle = StringUtils.hasText(spiTitle)
                    ? spiTitle
                    : (StringUtils.hasText(flowName) ? flowName : (flowCode != null ? flowCode : "审批流程"));
            Long bizId = parseBusinessId(instance.getBusinessId());
            String creatorName = resolveDisplayName(sourceUserId);
            List<Long> receiverUserIds = new ArrayList<>();

            for (String handlerId : handlerIds) {
                String userIdStr = handlerId.substring("user:".length());
                SysUser user = userService.getById(Long.parseLong(userIdStr));
                if (user == null) {
                    continue;
                }
                receiverUserIds.add(user.getId());
                String title = "审批待办：" + displayTitle;
                String content = "「" + nodeName + "」为您生成了新的审批待办，请及时处理（" + displayTitle + "）";

                // 1. 兼容写入旧版 flow_message
                FlowMessage msg = new FlowMessage();
                msg.setFlowCode(flowCode);
                msg.setFlowName(displayTitle);
                msg.setInstanceId(instance.getId());
                msg.setBusinessId(bizId);
                msg.setNodeName(nodeName);
                msg.setTitle(title);
                msg.setContent(content);
                msg.setReceiverId(user.getId());
                msg.setReceiverName(resolveDisplayName(handlerId));
                msg.setIsRead(0);
                msg.setCreatorId(sourceUserId);
                msg.setCreatorName(creatorName);
                msg.setDeleted(0);
                messageMapper.insert(msg);

                // 2. 兼容原 SSE 主题推送（保留点击直跳流程详情体验）
                if (StringUtils.hasText(user.getUsername())) {
                    TodoArrivedEvent event = TodoArrivedEvent.builder()
                            .messageId(String.valueOf(msg.getId()))
                            .flowCode(flowCode)
                            .flowName(displayTitle)
                            .instanceId(String.valueOf(instance.getId()))
                            .nodeName(nodeName)
                            .title(title)
                            .content(content)
                            .timestamp(System.currentTimeMillis())
                            .build();
                    sseService.sendToUser(user.getUsername(), SseTopics.FLOW_TODO_ARRIVED, event);
                }
            }

            // 3. 桥接统一消息中心（写入 sys_message 及邮件/企微等扩展渠道，跳过 SSE 防重复弹窗）
            if (!receiverUserIds.isEmpty() && eventPublisher != null) {
                Map<String, Object> vars = new LinkedHashMap<>();
                vars.put("nodeName", nodeName);
                vars.put("flowName", displayTitle);
                vars.put("flowCode", flowCode != null ? flowCode : "");
                vars.put("instanceId", String.valueOf(instance.getId()));
                vars.put(MessageCenterService.VAR_SKIP_SSE, true);

                eventPublisher.publishEvent(DomainMessageEvent.builder()
                        .eventCode(DomainMessageEvent.EVENT_TODO_ARRIVED)
                        .bizType("workflow")
                        .bizId(String.valueOf(instance.getId()))
                        .receiverIds(receiverUserIds)
                        .senderId(parseUserId(sourceUserId))
                        .senderName(creatorName)
                        .fallbackTitle("审批待办：" + displayTitle)
                        .fallbackContent("「" + nodeName + "」为您生成了新的审批待办，请及时处理（" + displayTitle + "）")
                        .variables(vars)
                        .build());
            }

            log.info("[消息通知] 审批通过后已向 {} 位下一节点办理人发送待办通知: instanceId={}, sourceUserId={}",
                    handlerIds.size(), instance.getId(), sourceUserId);
        } catch (Exception e) {
            log.warn("[消息通知] 发送审批待办通知异常 instanceId={}", instance.getId(), e);
        }
    }

    /**
     * 流程到达终态（通过/终止/驳回/作废等）时，发布 FLOW_COMPLETED 领域事件通知流程发起人
     */
    public void notifyFlowCompleted(String flowCode, Instance instance, String flowStatus, String message) {
        if (instance == null || instance.getId() == null || eventPublisher == null) {
            return;
        }
        try {
            Long initiatorId = parseUserId(instance.getCreateBy());
            if (initiatorId == null) {
                return;
            }
            String spiTitle = bizFlowHandlerRegistry != null
                    ? bizFlowHandlerRegistry.resolveBizTitle(instance.getId(), instance.getBusinessId()) : null;
            String flowName = StringUtils.hasText(spiTitle)
                    ? spiTitle
                    : (StringUtils.hasText(instance.getFlowName())
                    ? instance.getFlowName()
                    : (StringUtils.hasText(flowCode) ? flowCode : "业务审批"));
            String statusText = resolveFlowStatusText(flowStatus);

            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("flowCode", flowCode != null ? flowCode : "");
            vars.put("flowName", flowName);
            vars.put("statusText", statusText);
            vars.put("instanceId", String.valueOf(instance.getId()));
            if (StringUtils.hasText(message)) {
                vars.put("message", message);
            }

            eventPublisher.publishEvent(DomainMessageEvent.builder()
                    .eventCode(DomainMessageEvent.EVENT_FLOW_COMPLETED)
                    .bizType("workflow")
                    .bizId(String.valueOf(instance.getId()))
                    .receiverIds(List.of(initiatorId))
                    .senderName("流程引擎")
                    .fallbackTitle("流程审批完成")
                    .fallbackContent("您发起的流程「" + flowName + "」已" + statusText + "，请知悉。")
                    .variables(vars)
                    .build());
        } catch (Exception e) {
            log.warn("[消息通知] 发送流程终态通知异常 instanceId={}", instance.getId(), e);
        }
    }

    /**
     * 分页查询接收人的消息列表（默认未删除）
     */
    public Page<FlowMessage> listByReceiver(Long receiverId, long current, long size, Integer readStatus) {
        LambdaQueryWrapper<FlowMessage> wrapper = new LambdaQueryWrapper<FlowMessage>()
                .eq(FlowMessage::getReceiverId, receiverId)
                .eq(FlowMessage::getDeleted, 0)
                .orderByDesc(FlowMessage::getCreateTime);
        if (readStatus != null) {
            wrapper.eq(FlowMessage::getIsRead, readStatus);
        }
        return messageMapper.selectPage(new Page<>(current, size), wrapper);
    }

    /**
     * 未读消息数
     */
    public long countUnread(Long receiverId) {
        return messageMapper.selectCount(new LambdaQueryWrapper<FlowMessage>()
                .eq(FlowMessage::getReceiverId, receiverId)
                .eq(FlowMessage::getIsRead, 0)
                .eq(FlowMessage::getDeleted, 0));
    }

    /**
     * 批量标记已读（仅限当前接收人的消息）
     */
    public boolean markRead(List<Long> ids, Long receiverId) {
        if (ids == null || ids.isEmpty()) {
            return false;
        }
        return messageMapper.update(null, new LambdaUpdateWrapper<FlowMessage>()
                .eq(FlowMessage::getReceiverId, receiverId)
                .in(FlowMessage::getId, ids)
                .eq(FlowMessage::getIsRead, 0)
                .set(FlowMessage::getIsRead, 1)
                .set(FlowMessage::getReadTime, LocalDateTime.now())) > 0;
    }

    /**
     * 按流程实例 ID 清理关联的站内待办通知（重置/删除实例时联动清理）
     */
    public void deleteByInstanceId(Long instanceId) {
        if (instanceId == null) {
            return;
        }
        messageMapper.delete(new LambdaQueryWrapper<FlowMessage>()
                .eq(FlowMessage::getInstanceId, instanceId));
    }

    private String resolveFlowCode(Instance instance) {
        try {
            if (instance.getDefinitionId() == null) {
                return null;
            }
            Definition def = FlowEngine.defService().getById(instance.getDefinitionId());
            return def != null ? def.getFlowCode() : null;
        } catch (Exception e) {
            log.warn("[消息通知] 解析流程编码失败 definitionId={}", instance.getDefinitionId(), e);
            return null;
        }
    }

    private Long parseBusinessId(String businessId) {
        if (!StringUtils.hasText(businessId)) {
            return null;
        }
        try {
            return Long.parseLong(businessId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Long parseUserId(String userRef) {
        if (!StringUtils.hasText(userRef)) {
            return null;
        }
        String raw = userRef.trim();
        if (raw.startsWith("user:")) {
            raw = raw.substring("user:".length());
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String resolveFlowStatusText(String flowStatus) {
        if (flowStatus == null) {
            return "完成";
        }
        return switch (flowStatus) {
            case "8" -> "审批通过";
            case "2" -> "审批通过";
            case "3" -> "被驳回";
            case "4" -> "已终止";
            case "5" -> "已作废";
            case "6" -> "已撤销";
            case "9" -> "已退回";
            default -> "处理完成(" + flowStatus + ")";
        };
    }

    private String resolveDisplayName(String userRef) {
        if (!StringUtils.hasText(userRef)) {
            return "系统";
        }
        String idText = userRef.trim();
        try {
            if (idText.startsWith("user:")) {
                idText = idText.substring("user:".length());
            }
            SysUser user = userService.getById(Long.parseLong(idText));
            if (user == null) {
                return idText;
            }
            String name = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
            if (user.getDeptId() != null) {
                Dept dept = deptService.getById(user.getDeptId());
                if (dept != null && StringUtils.hasText(dept.getName())) {
                    return dept.getName() + "-" + name;
                }
            }
            return name;
        } catch (Exception e) {
            return userRef;
        }
    }
}
