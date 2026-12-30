package com.sk.boot.flowengine.handler;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.strategy.HandlerStrategy;
import org.dromara.warm.flow.core.utils.ExpressionUtil;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Warm-Flow 动态办理人表达式策略（{@code dyn:} 前缀）
 *
 * <p>注册至 Warm-Flow {@link ExpressionUtil}，在任务创建/流转时自动按流程实例中的
 * {@code _starterId} / {@code _starterDeptId} 解析发起人本人、本部门领导（沿组织树向上查找）、
 * 上级部门领导、本部门指定角色等动态办理人规则。
 *
 * @author sk
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DynamicHandlerStrategy implements HandlerStrategy {

    private final DynamicHandlerResolver dynamicHandlerResolver;

    @PostConstruct
    public void register() {
        ExpressionUtil.setExpression(this);
        log.info("[DynamicHandlerStrategy] 已注册 Warm-Flow 动态办理人解析策略 (prefix={})", getType());
    }

    @Override
    public String getType() {
        return DynamicHandlerResolver.PREFIX_DYN;
    }

    @Override
    public Object preEval(String expression, Map<String, Object> variable) {
        List<String> tokens = dynamicHandlerResolver.splitPermissionFlags(expression);
        List<String> resolved = new ArrayList<>();
        for (String token : tokens) {
            if (dynamicHandlerResolver.isDynamicOrComposite(token)) {
                resolved.addAll(dynamicHandlerResolver.resolveExpression(token, variable));
            } else {
                resolved.add(token);
            }
        }
        log.debug("[DynamicHandlerStrategy] eval {} -> {}", expression, resolved);
        return resolved;
    }
}
