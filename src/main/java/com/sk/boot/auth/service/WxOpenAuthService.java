package com.sk.boot.auth.service;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.sk.boot.auth.model.dto.WxOpenBindContext;
import com.sk.boot.auth.model.dto.WxOpenLoginContext;
import com.sk.boot.auth.model.req.WxOpenBindReq;
import com.sk.boot.auth.model.req.WxOpenExchangeReq;
import com.sk.boot.auth.model.resp.WxOpenAuthorizeResp;
import com.sk.boot.auth.model.resp.WxOpenLoginResultResp;
import com.sk.boot.common.constant.RedisConstants;
import com.sk.boot.common.enums.SocialPlatformEnum;
import com.sk.boot.common.exception.TokenInvalidException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.config.property.WxOpenProperties;
import com.sk.boot.framework.security.model.AuthenticationToken;
import com.sk.boot.framework.security.model.SecurityUser;
import com.sk.boot.framework.security.model.SecurityUserDetails;
import com.sk.boot.framework.security.token.TokenManager;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.model.entity.UserSocial;
import com.sk.boot.system.service.UserService;
import com.sk.boot.system.service.UserSocialService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 微信开放平台网站应用扫码登录（OAuth2 / snsapi_login）
 *
 * <p>完整流程：
 * <ol>
 *   <li>PC 端请求 {@link #generateAuthorizeUrl(String)} 获取 qrconnect 授权 URL 并渲染二维码</li>
 *   <li>用户微信扫码确认后，微信 302 到后端 {@link #handleCallback(String, String)}，携带 code 与 state</li>
 *   <li>后端校验并消费 state，用 code 换取 openid / unionid 与昵称头像</li>
 *   <li>已绑定系统账号：签发一次性 ticket，302 到前端回调页，前端调用 {@link #exchange(WxOpenExchangeReq)} 换 token</li>
 *   <li>未绑定系统账号：签发一次性 bindKey，302 到前端绑定页，前端调用 {@link #bind(WxOpenBindReq)} 绑定并登录</li>
 * </ol>
 * 令牌不出现在 302 URL 中，避免泄露到浏览器历史、Referer 与访问日志。
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(WxOpenProperties.class)
@Slf4j
public class WxOpenAuthService {

    private static final String AUTHORIZE_URL = "https://open.weixin.qq.com/connect/qrconnect";
    private static final String ACCESS_TOKEN_URL = "https://api.weixin.qq.com/sns/oauth2/access_token";
    private static final String USERINFO_URL = "https://api.weixin.qq.com/sns/userinfo";

    /** state 有效期（秒） */
    private static final int STATE_TTL_SECONDS = 300;
    /** 登录凭据有效期（秒），仅够前端完成一次换取 */
    private static final int LOGIN_TICKET_TTL_SECONDS = 60;
    /** 绑定凭据有效期（秒） */
    private static final int BIND_KEY_TTL_SECONDS = 600;
    /** 微信接口超时（毫秒） */
    private static final int WECHAT_HTTP_TIMEOUT = 5000;

    private final WxOpenProperties properties;
    private final RedisTemplate<String, Object> redisTemplate;
    private final UserSocialService userSocialService;
    private final UserService userService;
    private final AuthService authService;
    private final TokenManager tokenManager;

    /**
     * 生成微信扫码授权 URL 与一次性 state
     */
    public WxOpenAuthorizeResp generateAuthorizeUrl(String redirect) {
        requireConfigured();
        String safeRedirect = sanitizeRedirect(redirect);
        String state = IdUtil.fastSimpleUUID();
        // 直接存原始字符串，避免 Jackson 序列化后多出引号
        redisTemplate.opsForValue().set(
                key(RedisConstants.Auth.WX_OPEN_STATE, state), safeRedirect, STATE_TTL_SECONDS, TimeUnit.SECONDS);

        String url = AUTHORIZE_URL
                + "?appid=" + encode(properties.getAppid())
                + "&redirect_uri=" + encode(properties.getRedirectUri())
                + "&response_type=code"
                + "&scope=snsapi_login"
                + "&state=" + encode(state)
                + "#wechat_redirect";
        return WxOpenAuthorizeResp.builder()
                .authorizeUrl(url)
                .state(state)
                .expireSeconds(STATE_TTL_SECONDS)
                .appid(properties.getAppid())
                .redirectUri(properties.getRedirectUri())
                .build();
    }

    /**
     * 微信授权回调，返回前端应跳转的完整地址（含一次性 ticket 或 bindKey）
     */
    public String handleCallback(String code, String state) {
        requireConfigured();
        if (StrUtil.isBlank(code) || StrUtil.isBlank(state)) {
            throw new TokenInvalidException(ResultCode.WX_OPEN_CODE_INVALID);
        }

        // state 原子一次性消费，防 CSRF 与并发重放
        String stateKey = key(RedisConstants.Auth.WX_OPEN_STATE, state);
        Object rawState = redisTemplate.opsForValue().get(stateKey);
        if (rawState == null || !Boolean.TRUE.equals(redisTemplate.delete(stateKey))) {
            throw new TokenInvalidException(ResultCode.WX_OPEN_STATE_INVALID);
        }
        String redirect = sanitizeRedirect(String.valueOf(rawState));

        WxUserInfo wxUser = fetchWechatUser(code);
        String openid = wxUser.openid();

        // 优先按 WECHAT_OPEN + openid 查绑定；未命中再用 unionid 兜底（同一开放平台下跨应用互通）
        SecurityUser securityUser = userSocialService.getAuthInfoByOpenid(SocialPlatformEnum.WECHAT_OPEN, openid);
        if (securityUser == null && StrUtil.isNotBlank(wxUser.unionid())) {
            UserSocial social = userSocialService.getByUnionid(wxUser.unionid());
            if (social != null) {
                securityUser = userSocialService.getAuthInfoByUserId(social.getUserId());
                if (securityUser != null) {
                    // 补齐 WECHAT_OPEN 维度的 openid 绑定，避免每次都只能靠 unionid 兜底
                    userSocialService.bindOrUpdate(
                            social.getUserId(), SocialPlatformEnum.WECHAT_OPEN,
                            openid, wxUser.unionid(), wxUser.nickname(), wxUser.avatar(), null);
                }
            }
        }

        if (securityUser != null) {
            String ticket = IdUtil.fastSimpleUUID();
            WxOpenLoginContext ctx = new WxOpenLoginContext();
            ctx.setTicket(ticket);
            ctx.setUserId(securityUser.getUserId());
            ctx.setRedirect(redirect);
            saveJson(key(RedisConstants.Auth.WX_OPEN_LOGIN_TICKET, ticket), ctx, LOGIN_TICKET_TTL_SECONDS);
            log.info("微信开放平台扫码登录已关联系统用户, userId={}", securityUser.getUserId());
            return appendQuery(properties.getFrontendCallbackUrl(), "ticket", ticket);
        }

        String bindKey = IdUtil.fastSimpleUUID();
        WxOpenBindContext ctx = new WxOpenBindContext();
        ctx.setBindKey(bindKey);
        ctx.setOpenid(openid);
        ctx.setUnionid(wxUser.unionid());
        ctx.setNickname(wxUser.nickname());
        ctx.setAvatar(wxUser.avatar());
        ctx.setRedirect(redirect);
        saveJson(key(RedisConstants.Auth.WX_OPEN_BIND_KEY, bindKey), ctx, BIND_KEY_TTL_SECONDS);
        log.info("微信开放平台扫码登录未绑定系统账号, openid={}", openid);
        return appendQuery(properties.getFrontendBindUrl(), "bindKey", bindKey);
    }

    /**
     * 用一次性 ticket 换取系统会话令牌
     */
    public WxOpenLoginResultResp exchange(WxOpenExchangeReq req) {
        String key = key(RedisConstants.Auth.WX_OPEN_LOGIN_TICKET, req.getTicket());
        WxOpenLoginContext ctx = loadJson(key, WxOpenLoginContext.class);
        if (ctx == null || ctx.getUserId() == null) {
            throw new TokenInvalidException(ResultCode.WX_OPEN_TICKET_INVALID);
        }
        // 原子一次性消费，防并发重放
        if (!Boolean.TRUE.equals(redisTemplate.delete(key))) {
            throw new TokenInvalidException(ResultCode.WX_OPEN_TICKET_INVALID);
        }
        SecurityUser securityUser = userSocialService.getAuthInfoByUserId(ctx.getUserId());
        if (securityUser == null) {
            throw new TokenInvalidException(ResultCode.ACCOUNT_NOT_FOUND);
        }
        // JwtTokenManager.generateToken 不校验 UserDetails.enabled，这里必须显式拦截禁用账号
        if (!Integer.valueOf(1).equals(securityUser.getStatus())) {
            throw new TokenInvalidException(ResultCode.ACCOUNT_FROZEN);
        }
        return toLoginResult(issueToken(securityUser), ctx.getRedirect());
    }

    /**
     * 首次绑定时发送短信验证码，先校验 bindKey 有效性，避免给无关手机号发短信
     */
    public String sendBindSmsCode(String bindKey, String mobile) {
        loadBindContext(bindKey);
        requireValidMobile(mobile);
        return authService.sendSmsCode(mobile);
    }

    /**
     * 微信 openid 未关联系统用户时，强制校验手机号 + 短信验证码并绑定已有系统账号
     * <p>
     * 手机号必须唯一命中一条未删除的 sys_user 记录，不自动注册新用户，
     * 确保微信身份一定落到系统用户表后再签发令牌。
     */
    public WxOpenLoginResultResp bind(WxOpenBindReq req) {
        String key = key(RedisConstants.Auth.WX_OPEN_BIND_KEY, req.getBindKey());
        WxOpenBindContext ctx = loadBindContext(req.getBindKey());
        requireValidMobile(req.getMobile());

        // 先校验短信验证码，避免通过报错差异枚举系统内是否存在该手机号
        String smsKey = StrUtil.format(RedisConstants.Captcha.SMS_LOGIN_CODE, req.getMobile());
        Object cachedCode = redisTemplate.opsForValue().get(smsKey);
        if (cachedCode == null) {
            throw new TokenInvalidException(ResultCode.USER_VERIFICATION_CODE_EXPIRED);
        }
        if (!StrUtil.equals(String.valueOf(cachedCode), req.getSmsCode())) {
            throw new TokenInvalidException(ResultCode.USER_VERIFICATION_CODE_ERROR);
        }

        // sys_user.mobile 无唯一索引，必须显式判重后再关联，防止绑错人或 MyBatis 返回多条报错
        List<SysUser> matchedUsers = userService.lambdaQuery()
                .eq(SysUser::getMobile, req.getMobile())
                .eq(SysUser::getIsDeleted, 0)
                .list();
        if (matchedUsers.size() != 1) {
            log.warn("微信绑定手机号未能唯一关联系统用户, mobile={}, count={}",
                    req.getMobile(), matchedUsers.size());
            throw new TokenInvalidException(ResultCode.ACCOUNT_NOT_FOUND);
        }
        SecurityUser securityUser = userService.getAuthInfoByMobile(req.getMobile());
        if (securityUser == null || !Integer.valueOf(1).equals(securityUser.getStatus())) {
            throw new TokenInvalidException(ResultCode.ACCOUNT_FROZEN);
        }
        Long userId = securityUser.getUserId();

        // 防止把已属于其他用户的 openid 抢绑到当前账号
        UserSocial existing = userSocialService.getByPlatformAndOpenid(SocialPlatformEnum.WECHAT_OPEN, ctx.getOpenid());
        if (existing != null) {
            throw new TokenInvalidException(ResultCode.WX_OPEN_BIND_KEY_INVALID);
        }

        // 原子消费验证码与绑定凭据，杜绝并发重放与抢绑
        if (!Boolean.TRUE.equals(redisTemplate.delete(smsKey))) {
            throw new TokenInvalidException(ResultCode.USER_VERIFICATION_CODE_EXPIRED);
        }
        if (!Boolean.TRUE.equals(redisTemplate.delete(key))) {
            throw new TokenInvalidException(ResultCode.WX_OPEN_BIND_KEY_INVALID);
        }
        userSocialService.bindOrUpdate(
                userId,
                SocialPlatformEnum.WECHAT_OPEN,
                ctx.getOpenid(),
                ctx.getUnionid(),
                ctx.getNickname(),
                ctx.getAvatar(),
                null
        );
        log.info("微信开放平台账号绑定成功, userId={}, openid={}", userId, ctx.getOpenid());
        return toLoginResult(issueToken(securityUser), ctx.getRedirect());
    }

    private WxOpenBindContext loadBindContext(String bindKey) {
        WxOpenBindContext ctx = loadJson(key(RedisConstants.Auth.WX_OPEN_BIND_KEY, bindKey), WxOpenBindContext.class);
        if (ctx == null || StrUtil.isBlank(ctx.getOpenid())) {
            throw new TokenInvalidException(ResultCode.WX_OPEN_BIND_KEY_INVALID);
        }
        return ctx;
    }

    private void requireValidMobile(String mobile) {
        if (StrUtil.isBlank(mobile) || !mobile.matches("^1[3-9]\\d{9}$")) {
            throw new TokenInvalidException(ResultCode.PARAMETER_FORMAT_MISMATCH);
        }
    }

    /** 用 code 换取 openid/unionid，并尽力拉取昵称头像 */
    private WxUserInfo fetchWechatUser(String code) {
        String tokenUrl = ACCESS_TOKEN_URL
                + "?appid=" + encode(properties.getAppid())
                + "&secret=" + encode(properties.getSecret())
                + "&code=" + encode(code)
                + "&grant_type=authorization_code";
        JSONObject tokenJson = getWechatJson(tokenUrl);
        String openid = tokenJson.getStr("openid");
        String wxAccessToken = tokenJson.getStr("access_token");
        if (StrUtil.isBlank(openid) || StrUtil.isBlank(wxAccessToken)) {
            log.warn("微信 code 换取 openid 失败, errcode={}, errmsg={}",
                    tokenJson.getStr("errcode"), tokenJson.getStr("errmsg"));
            throw new TokenInvalidException(ResultCode.WX_OPEN_CODE_INVALID);
        }

        String nickname = null;
        String avatar = null;
        try {
            String infoUrl = USERINFO_URL
                    + "?access_token=" + encode(wxAccessToken)
                    + "&openid=" + encode(openid)
                    + "&lang=zh_CN";
            JSONObject infoJson = getWechatJson(infoUrl);
            nickname = infoJson.getStr("nickname");
            avatar = infoJson.getStr("headimgurl");
        } catch (Exception e) {
            // 昵称头像只是展示信息，拉取失败不影响登录主流程
            log.warn("获取微信用户信息失败, openid={}", openid, e);
        }
        return new WxUserInfo(openid, tokenJson.getStr("unionid"), nickname, avatar);
    }

    private JSONObject getWechatJson(String url) {
        try (HttpResponse response = HttpRequest.get(url).timeout(WECHAT_HTTP_TIMEOUT).execute()) {
            if (!response.isOk()) {
                log.error("微信接口 HTTP 异常, status={}", response.getStatus());
                throw new TokenInvalidException(ResultCode.WX_OPEN_API_ERROR);
            }
            JSONObject json = JSONUtil.parseObj(response.body());
            String errCode = json.getStr("errcode");
            if (StrUtil.isNotBlank(errCode) && !"0".equals(errCode)) {
                log.error("微信接口返回错误, errcode={}, errmsg={}", errCode, json.getStr("errmsg"));
                throw new TokenInvalidException(ResultCode.WX_OPEN_API_ERROR);
            }
            return json;
        } catch (TokenInvalidException e) {
            throw e;
        } catch (Exception e) {
            log.error("调用微信接口异常", e);
            throw new TokenInvalidException(ResultCode.WX_OPEN_API_ERROR);
        }
    }

    private AuthenticationToken issueToken(SecurityUser securityUser) {
        SecurityUserDetails details = new SecurityUserDetails(securityUser);
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                details, null, details.getAuthorities());
        return tokenManager.generateToken(authentication);
    }

    private WxOpenLoginResultResp toLoginResult(AuthenticationToken token, String redirect) {
        return WxOpenLoginResultResp.builder()
                .tokenType(token.getTokenType())
                .accessToken(token.getAccessToken())
                .refreshToken(token.getRefreshToken())
                .expiresIn(token.getExpiresIn())
                .redirect(sanitizeRedirect(redirect))
                .build();
    }

    private void requireConfigured() {
        if (StrUtil.hasBlank(properties.getAppid(), properties.getSecret(),
                properties.getRedirectUri(), properties.getFrontendCallbackUrl(),
                properties.getFrontendBindUrl(), properties.getFrontendLoginUrl())
                || properties.getAppid().startsWith("Your_")
                || properties.getSecret().startsWith("Your_")) {
            throw new TokenInvalidException(ResultCode.WX_OPEN_NOT_CONFIGURED);
        }
    }

    /** 仅允许站内相对路径，防止开放重定向 */
    private String sanitizeRedirect(String redirect) {
        if (StrUtil.isBlank(redirect) || !redirect.startsWith("/")
                || redirect.startsWith("//") || redirect.contains("\\")) {
            return "/dashboard";
        }
        return redirect;
    }

    private void saveJson(String key, Object value, int ttlSeconds) {
        redisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value), ttlSeconds, TimeUnit.SECONDS);
    }

    private <T> T loadJson(String key, Class<T> clazz) {
        Object raw = redisTemplate.opsForValue().get(key);
        if (raw == null) {
            return null;
        }
        try {
            return JSONUtil.toBean(String.valueOf(raw), clazz);
        } catch (Exception e) {
            log.error("微信登录上下文反序列化失败, key={}", key, e);
            return null;
        }
    }

    private String key(String pattern, String value) {
        return StrUtil.format(pattern, value);
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private String appendQuery(String baseUrl, String name, String value) {
        String separator = baseUrl.contains("?") ? "&" : "?";
        return baseUrl + separator + name + "=" + encode(value);
    }

    private record WxUserInfo(String openid, String unionid, String nickname, String avatar) {
    }
}
