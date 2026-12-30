package com.sk.boot.auth.model.dto;

import lombok.Data;

/**
 * 微信授权成功后的登录上下文，以 JSON 形式短期存入 Redis
 */
@Data
public class WxOpenLoginContext {

    /** 一次性登录凭据 */
    private String ticket;

    /** 已绑定的系统用户 ID */
    private Long userId;

    /** 登录成功后前端跳转的站内路径 */
    private String redirect;
}
