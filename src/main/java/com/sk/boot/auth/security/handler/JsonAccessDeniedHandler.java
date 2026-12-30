package com.sk.boot.auth.security.handler;

import com.sk.boot.common.result.ResultCode;
import com.sk.boot.framework.web.util.ResponseWriter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 无权限访问处理器。
 * <p>
 * 归使用方，因为 JSON 响应格式因项目而异。
 *
 * @author Ray.Hao
 * @since 2.0.0
 */
public class JsonAccessDeniedHandler implements AccessDeniedHandler {

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) {
        ResponseWriter.writeError(
                response,
                ResultCode.ACCESS_PERMISSION_EXCEPTION,
                "权限不足：您没有访问该功能的权限，请联系管理员在「角色管理」中分配对应菜单或按钮权限"
        );
    }
}
