package com.sk.boot.auth.controller;

import cn.hutool.core.util.StrUtil;
import com.sk.boot.auth.model.req.WxOpenBindReq;
import com.sk.boot.auth.model.req.WxOpenExchangeReq;
import com.sk.boot.auth.model.resp.WxOpenAuthorizeResp;
import com.sk.boot.auth.model.resp.WxOpenLoginResultResp;
import com.sk.boot.auth.service.WxOpenAuthService;
import com.sk.boot.config.property.WxOpenProperties;
import com.sk.boot.common.annotation.RateLimit;
import com.sk.boot.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 微信开放平台网站应用扫码登录
 *
 * <p>authorize-url / callback / exchange / bind 均在未登录态调用：
 * state、ticket、bindKey 均由 Redis 一次性凭据保护。</p>
 */
@Tag(name = "01.认证中心")
@RestController
@RequestMapping("/api/v1/auth/wechat-open")
@RequiredArgsConstructor
@Slf4j
public class WxOpenAuthController {

    private final WxOpenAuthService wxOpenAuthService;
    private final WxOpenProperties wxOpenProperties;

    /** 获取微信扫码授权 URL，前端渲染为二维码 */
    @Operation(summary = "[微信扫码]获取授权二维码地址")
    @GetMapping("/authorize-url")
    @RateLimit(limit = 30, window = 60)
    public Result<WxOpenAuthorizeResp> authorizeUrl(
            @RequestParam(required = false) String redirect) {
        return Result.success(wxOpenAuthService.generateAuthorizeUrl(redirect));
    }

    /** 微信授权回调：302 跳转到前端回调页或绑定页 */
    @Operation(summary = "[微信扫码]微信授权回调")
    @GetMapping("/callback")
    public void callback(
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String errcode,
            @RequestParam(required = false) String errmsg,
            HttpServletResponse response) throws IOException {
        try {
            if (StrUtil.isNotBlank(errcode)) {
                log.warn("微信授权回调返回错误, errcode={}, errmsg={}", errcode, errmsg);
                redirectTo(response, loginErrorUrl("A0262"));
                return;
            }
            String target = wxOpenAuthService.handleCallback(code, state);
            redirectTo(response, target);
        } catch (Exception e) {
            log.error("微信授权回调处理失败", e);
            String errorCode = e instanceof com.sk.boot.common.exception.TokenInvalidException tex
                    ? tex.getResultCode().getCode()
                    : "B0001";
            redirectTo(response, loginErrorUrl(errorCode));
        }
    }

    /** 已绑定用户：用一次性 ticket 换取系统令牌 */
    @Operation(summary = "[微信扫码]换取系统令牌")
    @PostMapping("/exchange")
    @RateLimit(limit = 30, window = 60)
    public Result<WxOpenLoginResultResp> exchange(@Valid @RequestBody WxOpenExchangeReq req) {
        return Result.success(wxOpenAuthService.exchange(req));
    }

    /** 未绑定用户：发送绑定手机号短信验证码 */
    @Operation(summary = "[微信扫码]发送绑定手机号短信验证码")
    @PostMapping("/send-code")
    @RateLimit(limit = 10, window = 60)
    public Result<String> sendCode(
            @RequestParam String bindKey,
            @RequestParam String mobile) {
        return Result.success(wxOpenAuthService.sendBindSmsCode(bindKey, mobile));
    }

    /** 未绑定用户：输入手机号与短信验证码完成绑定并登录 */
    @Operation(summary = "[微信扫码]绑定已有系统账号")
    @PostMapping("/bind")
    @RateLimit(limit = 10, window = 60)
    public Result<WxOpenLoginResultResp> bind(@Valid @RequestBody WxOpenBindReq req) {
        return Result.success(wxOpenAuthService.bind(req));
    }

    private void redirectTo(HttpServletResponse response, String url) throws IOException {
        response.setStatus(HttpStatus.FOUND.value());
        response.setHeader(HttpHeaders.LOCATION, url);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    private String loginErrorUrl(String errorCode) {
        String base = StrUtil.blankToDefault(wxOpenProperties.getFrontendLoginUrl(), "/#/login");
        return base + "?wxError=" + errorCode;
    }
}
