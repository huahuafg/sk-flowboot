package com.sk.boot.support.message.service;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.support.common.SupportCacheInvalidationBroadcaster;
import com.sk.boot.support.message.mapper.SysMessageDeliveryMapper;
import com.sk.boot.support.message.mapper.SysMessageMapper;
import com.sk.boot.support.message.mapper.SysMessageTemplateMapper;
import com.sk.boot.support.message.model.dto.MessageTemplateSaveDTO;
import com.sk.boot.support.message.model.entity.SysMessage;
import com.sk.boot.support.message.model.entity.SysMessageDelivery;
import com.sk.boot.support.message.model.entity.SysMessageTemplate;
import com.sk.boot.support.message.model.event.DomainMessageEvent;
import com.sk.boot.support.message.spi.MessageChannelSender;
import com.sk.boot.support.message.spi.MessageChannelSenderRegistry;
import com.sk.boot.support.message.spi.MessageDispatchContext;
import com.sk.boot.support.message.spi.MessageSkippedException;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.UserService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 跨模块统一事件驱动消息中心服务
 *
 * <p>主业务事务提交后由独立线程池（{@code messageTaskExecutor}）异步执行多渠道投递，
 * 记录每条渠道投递状态（{@code PENDING / SUCCESS / SKIPPED / FAILED / DEAD}）以支持失败补偿重试，
 * 并通过 Redis Pub/Sub 广播模板缓存多节点失效。
 *
 * @author sk
 */
@Slf4j
@Service
public class MessageCenterService {

    public static final String VAR_SKIP_SSE = "_skipSse";
    private static final String CACHE_NAMESPACE = "msg_tpl";
    private static final int MAX_RETRY_COUNT = 5;

    private final SysMessageTemplateMapper templateMapper;
    private final SysMessageMapper messageMapper;
    private final SysMessageDeliveryMapper deliveryMapper;
    private final MessageChannelSenderRegistry senderRegistry;
    private final UserService userService;
    private final JsonMapper jsonMapper;
    private final ObjectProvider<SupportCacheInvalidationBroadcaster> broadcasterProvider;

    private final Cache<String, SysMessageTemplate> templateCache = Caffeine.newBuilder()
            .maximumSize(200)
            .expireAfterWrite(Duration.ofMinutes(10))
            .build();

    @Autowired
    public MessageCenterService(SysMessageTemplateMapper templateMapper,
                                SysMessageMapper messageMapper,
                                SysMessageDeliveryMapper deliveryMapper,
                                MessageChannelSenderRegistry senderRegistry,
                                UserService userService,
                                JsonMapper jsonMapper,
                                ObjectProvider<SupportCacheInvalidationBroadcaster> broadcasterProvider) {
        this.templateMapper = templateMapper;
        this.messageMapper = messageMapper;
        this.deliveryMapper = deliveryMapper;
        this.senderRegistry = senderRegistry;
        this.userService = userService;
        this.jsonMapper = jsonMapper;
        this.broadcasterProvider = broadcasterProvider;
    }

    /** 供单元测试直接构造 */
    public MessageCenterService(SysMessageTemplateMapper templateMapper,
                                SysMessageMapper messageMapper,
                                SysMessageDeliveryMapper deliveryMapper,
                                MessageChannelSenderRegistry senderRegistry,
                                UserService userService,
                                JsonMapper jsonMapper) {
        this(templateMapper, messageMapper, deliveryMapper, senderRegistry, userService, jsonMapper, null);
    }

    @PostConstruct
    public void initCacheSubscriber() {
        SupportCacheInvalidationBroadcaster broadcaster = broadcasterProvider != null
                ? broadcasterProvider.getIfAvailable() : null;
        if (broadcaster != null) {
            broadcaster.registerHandler(CACHE_NAMESPACE, templateCache::invalidate);
        }
    }

    @Async("messageTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDomainMessage(DomainMessageEvent event) {
        dispatch(event);
    }

    /**
     * 同步/异步执行消息投递（接收人去重 + 批量查询用户信息消除 N+1）
     */
    public void dispatch(DomainMessageEvent event) {
        if (event == null || event.getReceiverIds() == null || event.getReceiverIds().isEmpty()) {
            return;
        }
        Set<Long> uniqueReceiverIds = event.getReceiverIds().stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (uniqueReceiverIds.isEmpty()) {
            return;
        }

        SysMessageTemplate template = findTemplate(event.getEventCode());
        String title = renderTemplate(
                template != null ? template.getTitleTemplate() : event.getFallbackTitle(),
                event.getVariables(),
                StrUtil.blankToDefault(event.getFallbackTitle(), "系统通知"));
        String content = renderTemplate(
                template != null ? template.getContentTemplate() : event.getFallbackContent(),
                event.getVariables(),
                StrUtil.blankToDefault(event.getFallbackContent(), ""));

        boolean skipSse = event.getVariables() != null
                && Boolean.TRUE.equals(event.getVariables().get(VAR_SKIP_SSE));
        List<String> channels = resolveChannels(event, template).stream()
                .filter(ch -> !(skipSse && "SSE".equalsIgnoreCase(ch)))
                .toList();
        if (channels.isEmpty()) {
            return;
        }

        // 清理内部控制变量，避免透传到前台 extraJson
        Map<String, Object> cleanExtra = null;
        if (event.getVariables() != null && !event.getVariables().isEmpty()) {
            cleanExtra = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : event.getVariables().entrySet()) {
                if (!VAR_SKIP_SSE.equals(e.getKey())) {
                    cleanExtra.put(e.getKey(), e.getValue());
                }
            }
        }

        String sseTopic = template != null ? template.getSseTopic() : null;
        String eventId = IdUtil.fastSimpleUUID();

        // 批量加载接收用户信息（消除 N+1 查询）
        Map<Long, SysUser> userMap = Collections.emptyMap();
        if (userService != null) {
            List<SysUser> users = userService.listByIds(uniqueReceiverIds);
            if (users != null) {
                userMap = users.stream()
                        .filter(Objects::nonNull)
                        .collect(Collectors.toMap(SysUser::getId, Function.identity(), (a, b) -> a));
            }
        }

        for (Long receiverId : uniqueReceiverIds) {
            SysUser user = userMap.get(receiverId);
            MessageDispatchContext ctx = MessageDispatchContext.builder()
                    .eventId(eventId)
                    .eventCode(event.getEventCode())
                    .bizType(event.getBizType())
                    .bizId(event.getBizId())
                    .receiverId(receiverId)
                    .receiverUsername(user != null ? user.getUsername() : null)
                    .receiverDisplayName(user != null ? StrUtil.blankToDefault(user.getNickname(), user.getUsername()) : String.valueOf(receiverId))
                    .receiverEmail(user != null ? user.getEmail() : null)
                    .senderId(event.getSenderId())
                    .senderName(event.getSenderName())
                    .title(title)
                    .content(content)
                    .sseTopic(sseTopic)
                    .extra(cleanExtra)
                    .build();

            for (String channel : channels) {
                deliverSingleChannel(channel, ctx);
            }
        }
    }

    public void deliverSingleChannel(String channel, MessageDispatchContext ctx) {
        SysMessageDelivery delivery = new SysMessageDelivery();
        delivery.setEventId(ctx.getEventId());
        delivery.setEventCode(ctx.getEventCode());
        delivery.setChannel(channel);
        delivery.setReceiverId(ctx.getReceiverId());
        delivery.setTitle(ctx.getTitle());
        delivery.setContent(ctx.getContent());
        delivery.setStatus("PENDING");
        delivery.setRetryCount(0);
        try {
            delivery.setPayloadJson(jsonMapper.writeValueAsString(ctx));
        } catch (Exception e) {
            log.warn("[消息中心] 序列化投递上下文失败: {}", e.getMessage());
        }
        deliveryMapper.insert(delivery);

        executeDelivery(delivery, ctx);
    }

    public boolean retryDelivery(Long deliveryId) {
        SysMessageDelivery delivery = deliveryMapper.selectById(deliveryId);
        if (delivery == null || "SUCCESS".equals(delivery.getStatus()) || "SKIPPED".equals(delivery.getStatus())) {
            return false;
        }
        MessageDispatchContext ctx = deserializeContext(delivery);
        return executeDelivery(delivery, ctx);
    }

    public MessageDispatchContext deserializeContext(SysMessageDelivery delivery) {
        if (StrUtil.isNotBlank(delivery.getPayloadJson())) {
            try {
                return jsonMapper.readValue(delivery.getPayloadJson(), MessageDispatchContext.class);
            } catch (Exception e) {
                log.warn("[消息中心] 反序列化投递上下文失败: deliveryId={}, err={}", delivery.getId(), e.getMessage());
            }
        }
        return MessageDispatchContext.builder()
                .eventId(delivery.getEventId())
                .eventCode(delivery.getEventCode())
                .receiverId(delivery.getReceiverId())
                .title(delivery.getTitle())
                .content(delivery.getContent())
                .build();
    }

    private boolean executeDelivery(SysMessageDelivery delivery, MessageDispatchContext ctx) {
        Optional<MessageChannelSender> senderOpt = senderRegistry.findByChannel(delivery.getChannel());
        if (senderOpt.isEmpty()) {
            // 未知/未注册渠道直接置 DEAD 且清空下次重试时间，避免无限空转重试
            delivery.setStatus("DEAD");
            delivery.setNextRetryTime(null);
            delivery.setErrorMessage("未注册渠道发送器: " + delivery.getChannel());
            deliveryMapper.updateById(delivery);
            return false;
        }
        try {
            senderOpt.get().send(ctx);
            delivery.setStatus("SUCCESS");
            delivery.setNextRetryTime(null);
            delivery.setErrorMessage("");
            deliveryMapper.updateById(delivery);
            return true;
        } catch (MessageSkippedException skipEx) {
            delivery.setStatus("SKIPPED");
            delivery.setNextRetryTime(null);
            delivery.setErrorMessage(StrUtil.sub(skipEx.getMessage(), 0, 480));
            deliveryMapper.updateById(delivery);
            log.info("[消息中心] 渠道投递跳过: channel={}, receiverId={}, reason={}",
                    delivery.getChannel(), delivery.getReceiverId(), skipEx.getMessage());
            return false;
        } catch (Exception e) {
            int nextRetry = (delivery.getRetryCount() != null ? delivery.getRetryCount() : 0) + 1;
            delivery.setRetryCount(nextRetry);
            boolean dead = nextRetry >= MAX_RETRY_COUNT;
            delivery.setStatus(dead ? "DEAD" : "FAILED");
            delivery.setNextRetryTime(dead ? null : LocalDateTime.now().plusMinutes((long) Math.pow(2, Math.min(nextRetry, 5))));
            delivery.setErrorMessage(StrUtil.sub(e.getMessage(), 0, 480));
            deliveryMapper.updateById(delivery);
            log.warn("[消息中心] 渠道投递失败: channel={}, receiverId={}, retry={}, err={}",
                    delivery.getChannel(), delivery.getReceiverId(), nextRetry, e.getMessage());
            return false;
        }
    }

    public Page<SysMessage> pageMyMessages(Long receiverId, Integer isRead, long current, long size) {
        LambdaQueryWrapper<SysMessage> wrapper = new LambdaQueryWrapper<SysMessage>()
                .eq(SysMessage::getReceiverId, receiverId)
                .orderByDesc(SysMessage::getCreateTime);
        if (isRead != null) {
            wrapper.eq(SysMessage::getIsRead, isRead);
        }
        return messageMapper.selectPage(new Page<>(current, size), wrapper);
    }

    public long countUnread(Long receiverId) {
        return messageMapper.selectCount(new LambdaQueryWrapper<SysMessage>()
                .eq(SysMessage::getReceiverId, receiverId)
                .eq(SysMessage::getIsRead, 0));
    }

    public boolean markRead(List<Long> ids, Long receiverId) {
        if (ids == null || ids.isEmpty()) {
            return false;
        }
        return messageMapper.update(null, new LambdaUpdateWrapper<SysMessage>()
                .eq(SysMessage::getReceiverId, receiverId)
                .in(SysMessage::getId, ids)
                .eq(SysMessage::getIsRead, 0)
                .set(SysMessage::getIsRead, 1)
                .set(SysMessage::getReadTime, LocalDateTime.now())) > 0;
    }

    public boolean markAllRead(Long receiverId) {
        if (receiverId == null) {
            return false;
        }
        return messageMapper.update(null, new LambdaUpdateWrapper<SysMessage>()
                .eq(SysMessage::getReceiverId, receiverId)
                .eq(SysMessage::getIsRead, 0)
                .set(SysMessage::getIsRead, 1)
                .set(SysMessage::getReadTime, LocalDateTime.now())) > 0;
    }

    public List<SysMessageTemplate> listTemplates() {
        return templateMapper.selectList(new LambdaQueryWrapper<SysMessageTemplate>()
                .orderByAsc(SysMessageTemplate::getTemplateCode));
    }

    public SysMessageTemplate saveTemplate(MessageTemplateSaveDTO dto) {
        String code = dto.getTemplateCode().trim();
        // 校验活跃模板编码唯一性（兼容逻辑删除多次删建）
        LambdaQueryWrapper<SysMessageTemplate> dupQuery = new LambdaQueryWrapper<SysMessageTemplate>()
                .eq(SysMessageTemplate::getTemplateCode, code);
        if (dto.getId() != null) {
            dupQuery.ne(SysMessageTemplate::getId, dto.getId());
        }
        if (templateMapper.selectCount(dupQuery) > 0) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "消息模板编码已存在: " + code);
        }

        String oldCode = null;
        SysMessageTemplate entity;
        if (dto.getId() == null) {
            entity = new SysMessageTemplate();
        } else {
            entity = templateMapper.selectById(dto.getId());
            if (entity == null) {
                throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "消息模板不存在");
            }
            oldCode = entity.getTemplateCode();
        }

        entity.setTemplateCode(code);
        entity.setTemplateName(dto.getTemplateName().trim());
        entity.setChannels(dto.getChannels().trim());
        entity.setTitleTemplate(dto.getTitleTemplate().trim());
        entity.setContentTemplate(dto.getContentTemplate());
        entity.setSseTopic(StrUtil.blankToDefault(dto.getSseTopic(), "").trim());
        entity.setStatus(dto.getStatus() != null ? dto.getStatus() : 1);

        if (dto.getId() == null) {
            templateMapper.insert(entity);
        } else {
            templateMapper.updateById(entity);
        }

        invalidateAndBroadcast(oldCode);
        invalidateAndBroadcast(code);
        return entity;
    }

    public boolean deleteTemplate(Long id) {
        SysMessageTemplate existing = templateMapper.selectById(id);
        if (existing == null) {
            return false;
        }
        boolean ok = templateMapper.deleteById(id) > 0;
        if (ok) {
            invalidateAndBroadcast(existing.getTemplateCode());
        }
        return ok;
    }

    public Page<SysMessageDelivery> pageDeliveries(String status, long current, long size) {
        LambdaQueryWrapper<SysMessageDelivery> wrapper = new LambdaQueryWrapper<SysMessageDelivery>()
                .orderByDesc(SysMessageDelivery::getCreateTime);
        if (StrUtil.isNotBlank(status)) {
            wrapper.eq(SysMessageDelivery::getStatus, status.trim());
        }
        return deliveryMapper.selectPage(new Page<>(current, size), wrapper);
    }

    private SysMessageTemplate findTemplate(String eventCode) {
        if (StrUtil.isBlank(eventCode) || templateMapper == null) {
            return null;
        }
        String code = eventCode.trim();
        SysMessageTemplate cached = templateCache.getIfPresent(code);
        if (cached != null) {
            return cached;
        }
        SysMessageTemplate tpl = templateMapper.selectOne(new LambdaQueryWrapper<SysMessageTemplate>()
                .eq(SysMessageTemplate::getTemplateCode, code)
                .eq(SysMessageTemplate::getStatus, 1)
                .last("LIMIT 1"));
        if (tpl != null) {
            templateCache.put(code, tpl);
        }
        return tpl;
    }

    private void invalidateAndBroadcast(String templateCode) {
        if (StrUtil.isBlank(templateCode)) {
            return;
        }
        String key = templateCode.trim();
        templateCache.invalidate(key);
        SupportCacheInvalidationBroadcaster broadcaster = broadcasterProvider != null
                ? broadcasterProvider.getIfAvailable() : null;
        if (broadcaster != null) {
            broadcaster.publish(CACHE_NAMESPACE, key);
        }
    }

    private List<String> resolveChannels(DomainMessageEvent event, SysMessageTemplate template) {
        if (event.getChannels() != null && !event.getChannels().isEmpty()) {
            return event.getChannels();
        }
        if (template != null && StrUtil.isNotBlank(template.getChannels())) {
            return Arrays.stream(template.getChannels().split(","))
                    .map(String::trim)
                    .filter(StrUtil::isNotBlank)
                    .toList();
        }
        return List.of("IN_APP", "SSE");
    }

    /**
     * 轻量级 ${key} 占位符替换
     */
    public String renderTemplate(String template, Map<String, Object> variables, String fallback) {
        if (StrUtil.isBlank(template)) {
            return fallback;
        }
        String result = template;
        if (variables != null) {
            for (Map.Entry<String, Object> entry : variables.entrySet()) {
                String placeholder = "${" + entry.getKey() + "}";
                String val = entry.getValue() != null ? String.valueOf(entry.getValue()) : "";
                result = result.replace(placeholder, val);
            }
        }
        return result;
    }
}
