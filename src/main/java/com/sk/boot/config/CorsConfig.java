package com.sk.boot.config;

import com.sk.boot.config.property.SecurityProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

/**
 * CORS 资源共享配置
 * <p>
 * 允许的来源白名单由 {@code security.cors.allowed-origin-patterns} 显式配置，
 * 不再硬编码 {@code *} 放行任意第三方站点携带凭证跨域。
 *
 * @author haoxr
 * @since 2023/4/17
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class CorsConfig {

    private final SecurityProperties securityProperties;

    @Bean
    public FilterRegistrationBean<CorsFilter> filterRegistrationBean() {
        CorsConfiguration corsConfiguration = new CorsConfiguration();
        List<String> allowedOriginPatterns = securityProperties.getCors() != null
                ? securityProperties.getCors().getAllowedOriginPatterns()
                : List.of();
        List<String> sanitized = CollectionUtils.isEmpty(allowedOriginPatterns)
                ? List.of()
                : allowedOriginPatterns.stream()
                        .filter(StringUtils::hasText)
                        .map(String::trim)
                        .toList();

        if (!sanitized.isEmpty()) {
            corsConfiguration.setAllowedOriginPatterns(sanitized);
            if (sanitized.contains("*")) {
                log.warn("[CORS] 当前配置了通配来源 '*'，请仅用于本地调试，切勿在生产环境使用");
            }
        } else {
            log.info("[CORS] 未配置 security.cors.allowed-origin-patterns，默认拒绝跨站请求");
        }
        // 允许请求头与方法
        corsConfiguration.addAllowedHeader(CorsConfiguration.ALL);
        corsConfiguration.addAllowedMethod(CorsConfiguration.ALL);
        // 仅在存在明确来源白名单时允许携带凭证
        corsConfiguration.setAllowCredentials(!sanitized.isEmpty());

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", corsConfiguration);
        CorsFilter corsFilter = new CorsFilter(source);

        FilterRegistrationBean<CorsFilter> filterRegistrationBean = new FilterRegistrationBean<>(corsFilter);
        filterRegistrationBean.setOrder(-101);  // 小于 SpringSecurity Filter 的 Order(-100) 即可

        return filterRegistrationBean;
    }
}