package com.sk.boot.common.constant;

/**
 * Redis 常量
 *
 * @author Theo
 * @since 4.3.1
 */
public interface RedisConstants {

    /**
     * 限流相关键
     */
    interface RateLimit {
        /** 接口级限流 Key（示例：rate_limit:api:{user}:{uri}） */
        String API = "rate_limit:{}:{}:{}";

        /** IP 全局限流 Key（示例：rate_limit:ip:192.168.1.100） */
        String IP = "rate_limit:ip:{}";
    }

    /**
     * 分布式锁相关键
     */
    interface Lock {
        String RESUBMIT = "lock:resubmit:{}:{}"; // 防重复提交（示例：lock:resubmit:userIdentifier:requestIdentifier）
        String AUDIT_CHAIN = "audit:chain:{}:{}"; // 审计哈希链串行追加锁（示例：audit:chain:workflow:123）
    }

    /**
     * 认证模块
     */
    interface Auth {
        // 存储访问令牌对应的用户会话信息（accessToken -> UserSession）
        String ACCESS_TOKEN_USER = "auth:token:access:{}";
        // 存储刷新令牌对应的用户会话信息（refreshToken -> UserSession）
        String REFRESH_TOKEN_USER = "auth:token:refresh:{}";
        // 用户与访问令牌的映射（userId -> accessToken）
        String USER_ACCESS_TOKEN = "auth:user:access:{}";
        // 用户与刷新令牌的映射（userId -> refreshToken））
        String USER_REFRESH_TOKEN = "auth:user:refresh:{}";
        // 已撤销 Token 的 JTI（单端退出/会话注销）：如果 jti 在撤销列表中，则 Token 立即无效
        String BLACKLIST_TOKEN = "auth:token:blacklist:{}";
        String REVOKED_JTI = BLACKLIST_TOKEN;
        // 用户 Token 版本号（用于按用户失效历史 JWT）：token.tokenVersion != redis.tokenVersion => token 无效
        String USER_TOKEN_VERSION = "auth:user:token_version:{}";
        // 扫码登录票据上下文（ticket -> QrCodeLoginContext）
        String QR_CODE_LOGIN = "auth:qr_code:{}";
        // 微信开放平台 OAuth state（state -> 登录后跳转的站内路径）
        String WX_OPEN_STATE = "auth:wx_open:state:{}";
        // 微信开放平台一次性登录凭据（ticket -> WxOpenLoginContext）
        String WX_OPEN_LOGIN_TICKET = "auth:wx_open:login_ticket:{}";
        // 微信开放平台一次性绑定凭据（bindKey -> WxOpenBindContext）
        String WX_OPEN_BIND_KEY = "auth:wx_open:bind_key:{}";
    }

    /**
     * 验证码模块
     */
    interface Captcha {
        String IMAGE_CODE = "captcha:image:{}";              // 图形验证码
        String SMS_LOGIN_CODE = "captcha:sms_login:{}";      // 登录短信验证码
        String SMS_LOGIN_COOLDOWN = "captcha:sms_login:cooldown:{}"; // 同手机号发送冷却
        String SMS_REGISTER_CODE = "captcha:sms_register:{}";// 注册短信验证码
        String MOBILE_CODE = "captcha:mobile:{}";            // 绑定、更换手机验证码
        String EMAIL_CODE = "captcha:email:{}";              // 邮箱验证码
    }

    /**
     * 系统模块
     */
    interface System {
        String CONFIG = "system:config";                 // 系统配置
        String ROLE_PERMS = "system:role:perms"; // 系统角色和权限映射
    }

}
