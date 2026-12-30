package com.sk.boot.support.print.spi;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 打印数据源 SPI 注册中心
 *
 * @author sk
 */
@Component
public class PrintDataProviderRegistry {

    private final ObjectProvider<PrintDataProvider> providerStream;
    private final List<PrintDataProvider> staticProviders;

    @Autowired
    public PrintDataProviderRegistry(ObjectProvider<PrintDataProvider> providerStream) {
        this.providerStream = providerStream;
        this.staticProviders = null;
    }

    /** 供单元测试直接构造 */
    public PrintDataProviderRegistry(List<PrintDataProvider> providers) {
        this.providerStream = null;
        this.staticProviders = providers == null ? Collections.emptyList() : List.copyOf(providers);
    }

    public Optional<PrintDataProvider> findByBizType(String bizType) {
        if (!StringUtils.hasText(bizType)) {
            return Optional.empty();
        }
        String target = bizType.trim();
        List<PrintDataProvider> list = staticProviders != null
                ? staticProviders
                : (providerStream == null ? Collections.emptyList() : providerStream.orderedStream().toList());
        return list.stream()
                .filter(p -> target.equalsIgnoreCase(p.getBizType()))
                .findFirst();
    }
}
