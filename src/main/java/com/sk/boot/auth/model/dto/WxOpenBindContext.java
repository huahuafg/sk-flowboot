package com.sk.boot.auth.model.dto;

import lombok.Data;

/**
 * 微信账号尚未绑定系统账号时的绑定上下文，以 JSON 形式短期存入 Redis
 */
@Data
public class WxOpenBindContext {

    /** 一次性绑定凭据 */
    private String bindKey;

    /** 微信 openid（网站应用维度唯一） */
    private String openid;

    /** 微信 unionid（同一开放平台账号下跨应用唯一，可能为空） */
    private String unionid;

    /** 微信昵称 */
    private String nickname;

    /** 微信头像 */
    private String avatar;

    /** 绑定成功后前端跳转的站内路径 */
    private String redirect;
}
