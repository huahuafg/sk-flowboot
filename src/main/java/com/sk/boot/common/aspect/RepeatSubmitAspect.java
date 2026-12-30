package com.sk.boot.common.aspect;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.json.JSONUtil;
import com.sk.boot.common.constant.RedisConstants;
import com.sk.boot.common.constant.SecurityConstants;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.annotation.RepeatSubmit;
import com.sk.boot.common.util.IPUtils;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.ui.ModelMap;
import org.springframework.validation.BindingResult;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.OutputStream;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 防重复提交切面
 *
 * @author Ray.Hao
 * @since 4.3.1
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class RepeatSubmitAspect {

    private final RedissonClient redissonClient;

    @Pointcut("@annotation(repeatSubmit)")
    public void repeatSubmitPointCut(RepeatSubmit repeatSubmit) {
    }

    @Around(value = "repeatSubmitPointCut(repeatSubmit)", argNames = "pjp,repeatSubmit")
    public Object handleRepeatSubmit(ProceedingJoinPoint pjp, RepeatSubmit repeatSubmit) throws Throwable {
        String lockKey = buildLockKey(pjp);

        int expire = repeatSubmit.expire();
        RLock lock = redissonClient.getLock(lockKey);

        boolean locked = lock.tryLock(0, expire, TimeUnit.SECONDS);
        if (!locked) {
            throw new BusinessException(ResultCode.DUPLICATE_SUBMISSION);
        }
        return pjp.proceed();
    }

    /**
     * 生成防重复提交锁的 key
     * <p>
     * key 由「用户标识 + 接口(method:URI) + 请求体哈希」组成：只有同一用户在同一接口提交
     * 完全相同的请求体才视为重复提交；若仅按 method:URI 生成，同一接口的不同提交
     * （如新增菜单与新增目录）会在窗口内被误判为重复。
     */
    private String buildLockKey(ProceedingJoinPoint pjp) {
        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
        String userIdentifier = getUserIdentifier(request);
        String requestIdentifier = StrUtil.join(":", request.getMethod(), request.getRequestURI());
        String bodyHash = DigestUtil.sha256Hex(serializeArgs(pjp.getArgs()));
        return StrUtil.format(RedisConstants.Lock.RESUBMIT, userIdentifier, requestIdentifier + ":" + bodyHash);
    }

    /**
     * 过滤不可直接 JSON 序列化的框架/流对象，避免触发序列化异常导致业务请求失败
     */
    String serializeArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return "[]";
        }
        List<Object> serializableArgs = new ArrayList<>(args.length);
        for (Object arg : args) {
            if (isNonSerializableFrameworkArg(arg)) {
                continue;
            }
            serializableArgs.add(arg);
        }
        try {
            return JSONUtil.toJsonStr(serializableArgs);
        } catch (Exception e) {
            log.warn("[RepeatSubmit] 请求参数 JSON 序列化降级: {}", e.getMessage());
            StringBuilder sb = new StringBuilder("[");
            for (Object arg : serializableArgs) {
                if (sb.length() > 1) {
                    sb.append(',');
                }
                sb.append(arg == null ? "null" : arg.getClass().getName() + ":" + System.identityHashCode(arg));
            }
            sb.append(']');
            return sb.toString();
        }
    }

    private boolean isNonSerializableFrameworkArg(Object arg) {
        if (arg == null) {
            return false;
        }
        if (arg instanceof ServletRequest
                || arg instanceof ServletResponse
                || arg instanceof MultipartFile
                || arg instanceof BindingResult
                || arg instanceof InputStream
                || arg instanceof OutputStream
                || arg instanceof HttpSession
                || arg instanceof Principal
                || arg instanceof Model
                || arg instanceof ModelMap) {
            return true;
        }
        if (arg instanceof Object[] array) {
            for (Object item : array) {
                if (isNonSerializableFrameworkArg(item)) {
                    return true;
                }
            }
        } else if (arg instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (isNonSerializableFrameworkArg(item)) {
                    return true;
                }
            }
        } else if (arg instanceof Map<?, ?> map) {
            for (Object value : map.values()) {
                if (isNonSerializableFrameworkArg(value)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 获取用户唯一标识
     * 1. 从请求头中获取 Token，使用 SHA-256 加密 Token 作为用户唯一标识
     * 2. 如果 Token 为空，使用 IP 作为用户唯一标识
     */
    private String getUserIdentifier(HttpServletRequest request) {
        String userIdentifier;
        String tokenHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (StrUtil.isNotBlank(tokenHeader) && tokenHeader.startsWith(SecurityConstants.BEARER_TOKEN_PREFIX)) {
            String rawToken = tokenHeader.substring(SecurityConstants.BEARER_TOKEN_PREFIX.length());
            userIdentifier = DigestUtil.sha256Hex(rawToken);
        } else {
            userIdentifier = IPUtils.getIpAddr(request);
        }
        return userIdentifier;
    }

}
