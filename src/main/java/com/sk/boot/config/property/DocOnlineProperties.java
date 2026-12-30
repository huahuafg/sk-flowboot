package com.sk.boot.config.property;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * DocOnline 在线文档服务配置属性
 *
 * <p>API Secret 仅后端托管，严禁下发至前端。
 *
 * @author sk
 */
@Data
@Component
@ConfigurationProperties(prefix = "doconline")
public class DocOnlineProperties {

    /** 是否启用 DocOnline 在线预览/编辑 */
    private boolean enabled = false;

    /** DocOnline 服务基础地址，如 http://localhost:8080 */
    private String baseUrl = "";

    /** 应用唯一标识 X-API-Key */
    private String apiKey = "";

    /** 签名密钥（仅后端使用） */
    private String apiSecret = "";

    /** SK-FlowBoot 回调基地址（供 doconline 保存后回调），如 http://localhost:8000 */
    private String callbackBaseUrl = "";

    /** HTTP 请求超时时间（毫秒） */
    private int timeoutMs = 15000;
}
