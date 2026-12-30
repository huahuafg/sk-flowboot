package com.sk.boot.auth.model.resp;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * 微信扫码登录最终认证结果：会话令牌与登录后跳转路径
 */
@Data
@Builder
@Schema(description = "微信扫码登录结果")
public class WxOpenLoginResultResp {

    @Schema(description = "令牌类型")
    private String tokenType;

    @Schema(description = "访问令牌")
    private String accessToken;

    @Schema(description = "刷新令牌")
    private String refreshToken;

    @Schema(description = "过期时间（秒）")
    private Integer expiresIn;

    @Schema(description = "登录成功后前端跳转的站内路径")
    private String redirect;
}
