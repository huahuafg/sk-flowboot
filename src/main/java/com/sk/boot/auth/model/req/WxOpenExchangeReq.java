package com.sk.boot.auth.model.req;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 用微信登录一次性凭据换取系统令牌
 */
@Data
public class WxOpenExchangeReq {

    @NotBlank(message = "登录凭据不能为空")
    private String ticket;
}
