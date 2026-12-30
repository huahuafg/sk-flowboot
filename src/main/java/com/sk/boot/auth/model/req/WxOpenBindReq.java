package com.sk.boot.auth.model.req;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 微信账号首次登录时强制绑定手机号（手机号需已关联系统用户）
 */
@Data
public class WxOpenBindReq {

    @NotBlank(message = "绑定凭据不能为空")
    private String bindKey;

    @NotBlank(message = "手机号不能为空")
    private String mobile;

    @NotBlank(message = "短信验证码不能为空")
    private String smsCode;
}
