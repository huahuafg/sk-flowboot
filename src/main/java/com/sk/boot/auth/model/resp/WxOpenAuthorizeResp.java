package com.sk.boot.auth.model.resp;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * 微信开放平台扫码授权地址响应
 */
@Data
@Builder
@Schema(description = "微信扫码授权地址")
public class WxOpenAuthorizeResp {

    /** 二维码内容：微信 qrconnect 授权 URL */
    @Schema(description = "微信扫码授权 URL")
    private String authorizeUrl;

    /** 一次性 CSRF 校验状态 */
    @Schema(description = "state")
    private String state;

    /** state 有效期（秒） */
    @Schema(description = "有效期（秒）")
    private Integer expireSeconds;

    /** 微信开放平台网站应用 AppID，供官方 WXLogin 组件使用 */
    @Schema(description = "AppID")
    private String appid;

    /** 授权回调地址，供官方 WXLogin 组件使用 */
    @Schema(description = "授权回调地址")
    private String redirectUri;
}
