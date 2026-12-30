package com.sk.boot.config.property;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 微信开放平台（网站应用扫码登录）配置属性
 * <p>
 * 与 wx.miniapp（小程序）属于不同的开放平台应用，AppID/AppSecret 不可混用。
 */
@Data
@ConfigurationProperties(prefix = "wx.open")
public class WxOpenProperties {

    /** 微信开放平台网站应用 AppID */
    private String appid;

    /** 微信开放平台网站应用 AppSecret */
    private String secret;

    /** 授权回调地址，必须是后端完整 URL，且其域名与开放平台配置的「授权回调域名」一致 */
    private String redirectUri;

    /** 已绑定用户在微信回调后跳转的前端地址（如 http://localhost:3000/#/social-callback） */
    private String frontendCallbackUrl;

    /** 未绑定用户在微信回调后跳转的前端绑定页地址（如 http://localhost:3000/#/social-bind） */
    private String frontendBindUrl;

    /** 微信回调失败时跳转的前端登录页地址（如 http://localhost:3000/#/login） */
    private String frontendLoginUrl;
}
