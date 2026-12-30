package com.sk.boot.support.file.spi;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 业务附件 SPI 注册中心
 *
 * <p>通过 {@link ObjectProvider} 延迟发现 Spring 容器中所有 {@link BizAttachmentHandler} 实现，
 * 避免循环依赖。
 *
 * @author sk
 */
@Component
public class BizAttachmentHandlerRegistry {

    private final ObjectProvider<BizAttachmentHandler> handlerProvider;
    private final List<BizAttachmentHandler> staticHandlers;

    @Autowired
    public BizAttachmentHandlerRegistry(ObjectProvider<BizAttachmentHandler> handlerProvider) {
        this.handlerProvider = handlerProvider;
        this.staticHandlers = null;
    }

    /** 供单元测试直接构造 */
    public BizAttachmentHandlerRegistry(List<BizAttachmentHandler> handlers) {
        this.handlerProvider = null;
        this.staticHandlers = handlers == null ? Collections.emptyList() : List.copyOf(handlers);
    }

    private List<BizAttachmentHandler> getHandlers() {
        if (staticHandlers != null) {
            return staticHandlers;
        }
        return handlerProvider == null ? Collections.emptyList() : handlerProvider.orderedStream().toList();
    }

    public Optional<BizAttachmentHandler> findByBizType(String bizType) {
        if (!StringUtils.hasText(bizType)) {
            return Optional.empty();
        }
        String target = bizType.trim();
        return getHandlers().stream()
                .filter(h -> target.equalsIgnoreCase(h.getBizType()))
                .findFirst();
    }
}
