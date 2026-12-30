package com.sk.boot.auth.service;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.sk.boot.common.constant.RedisConstants;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.config.property.AliyunSmsProperties;
import com.sk.boot.auth.model.resp.CaptchaInfo;
import com.sk.boot.framework.security.model.AuthenticationToken;
import com.sk.boot.framework.security.token.TokenManager;
import com.sk.boot.auth.security.token.SmsAuthenticationToken;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.sms.SmsTypeEnum;
import com.sk.boot.support.sms.SmsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 认证服务
 *
 * @author Ray.Hao
 * @since 2.4.0
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final TokenManager tokenManager;

    private final SmsService smsService;
    private final AliyunSmsProperties aliyunSmsProperties;
    private final RedisTemplate<String, Object> redisTemplate;
    private final CaptchaService captchaService;

    /**
     * 用户名密码登录
     *
     * @param username 用户名
     * @param password 密码
     * @return 访问令牌
     */
    public AuthenticationToken login(String username, String password) {
        // 1. 创建用于密码认证的令牌（未认证）
        UsernamePasswordAuthenticationToken authenticationToken =
                new UsernamePasswordAuthenticationToken(username.trim(), password);

        // 2. 执行认证（认证中）
        // 说明：这里的认证流程由 Spring Security 提供的 AuthenticationManager 执行。
        // 默认情况下会委托给 DaoAuthenticationProvider：
        // 1) retrieveUser(...)：内部通过 UserDetailsService.loadUserByUsername(...) 获取用户信息（本项目为 SecurityUserDetailsService 实现）
        // 2) additionalAuthenticationChecks(...)：对比请求密码与用户存储密码（由 PasswordEncoder 完成匹配）
        // 认证通过后返回已认证的 Authentication（principal 为 SecurityUserDetails，authorities 为角色/权限集合）。
        Authentication authentication = authenticationManager.authenticate(authenticationToken);

        // 3. 认证成功后生成 JWT 令牌，并存入 Security 上下文，供登录日志 AOP 使用（已认证）
        AuthenticationToken authenticationTokenResponse =
                tokenManager.generateToken(authentication);
        SecurityContextHolder.getContext().setAuthentication(authentication);
        return authenticationTokenResponse;
    }

    /**
     * 发送登录短信验证码
     *
     * @param mobile 手机号
     * @return 仅本地测试模式（未配置真实短信服务）返回测试验证码，生产模式返回 null
     */
    public String sendSmsCode(String mobile) {
        if (StrUtil.isBlank(mobile) || !mobile.matches("^1[3-9]\\d{9}$")) {
            throw new BusinessException(ResultCode.PARAMETER_FORMAT_MISMATCH);
        }

        // 手机号维度 60 秒冷却（IP 维度限流由 @RateLimit 控制，避免同 NAT 下互相影响）
        String cooldownKey = StrUtil.format(RedisConstants.Captcha.SMS_LOGIN_COOLDOWN, mobile);
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(cooldownKey, "1", 60, TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(acquired)) {
            throw new BusinessException(ResultCode.SMS_SEND_FREQUENTLY);
        }

        String code;
        String devCode = null;
        if (isSmsMockMode()) {
            // 未配置真实阿里云短信参数，使用固定测试验证码便于本地联调
            code = "1234";
            devCode = code;
            log.warn("阿里云短信未配置，使用本地测试验证码 {}（手机号={}）", code, mobile);
        } else {
            code = RandomUtil.randomNumbers(6);
            Map<String, String> templateParams = new HashMap<>();
            templateParams.put("code", code);
            try {
                if (!smsService.send(mobile, SmsTypeEnum.LOGIN, templateParams)) {
                    redisTemplate.delete(cooldownKey);
                    throw new BusinessException(ResultCode.SMS_SEND_FAILED);
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                redisTemplate.delete(cooldownKey);
                log.error("发送短信验证码失败, mobile={}", mobile, e);
                throw new BusinessException(ResultCode.SMS_SEND_FAILED);
            }
        }

        // 缓存验证码至 Redis，用于短信登录与微信首次绑定校验
        redisTemplate.opsForValue().set(
                StrUtil.format(RedisConstants.Captcha.SMS_LOGIN_CODE, mobile), code, 5, TimeUnit.MINUTES);
        return devCode;
    }

    /** 阿里云短信参数仍为占位符时视为本地测试模式 */
    private boolean isSmsMockMode() {
        AliyunSmsProperties properties = aliyunSmsProperties;
        return properties == null
                || StrUtil.hasBlank(properties.getAccessKeyId(), properties.getAccessKeySecret(), properties.getSignName())
                || properties.getAccessKeyId().startsWith("your-")
                || properties.getAccessKeySecret().startsWith("your-")
                || properties.getSignName().startsWith("your-");
    }

    /**
     * 短信验证码登录
     *
     * @param mobile 手机号
     * @param code   验证码
     * @return 访问令牌
     */
    public AuthenticationToken loginBySms(String mobile, String code) {
        // 1. 创建用户短信验证码认证的令牌（未认证）
        SmsAuthenticationToken smsAuthenticationToken = new SmsAuthenticationToken(mobile, code);

        // 2. 执行认证（认证中）
        Authentication authentication = authenticationManager.authenticate(smsAuthenticationToken);

        // 3. 认证成功后生成 JWT 令牌，并存入 Security 上下文，供登录日志 AOP 使用（已认证）
        AuthenticationToken authenticationToken = tokenManager.generateToken(authentication);
        SecurityContextHolder.getContext().setAuthentication(authentication);
        return authenticationToken;
    }

    /**
     * 注销登录
     */
    public void logout() {
        String token = SecurityUtils.getAccessToken();
        if (StrUtil.isNotBlank(token)) {
            tokenManager.invalidateToken(token);
            // 清除Security上下文
            SecurityContextHolder.clearContext();
        }
    }

    /**
     * 获取验证码
     */
    public CaptchaInfo getCaptcha() {
        return captchaService.generate();
    }

    /**
     * 刷新token
     *
     * @param refreshToken 刷新令牌
     * @return 新的访问令牌
     */
    public AuthenticationToken refreshToken(String refreshToken) {
        return tokenManager.refreshToken(refreshToken);
    }

}
