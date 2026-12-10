package org.example.aispingboot.util;

import cn.hutool.json.JSONUtil;
import jakarta.annotation.Resource;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.example.aispingboot.DTO.response.UserLoginResponseDTO;
import org.example.aispingboot.common.ResultCode;
import org.example.aispingboot.config.SecurityConfig;
import org.example.aispingboot.enumClass.UserStatus;
import org.example.aispingboot.service.UserService;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

public class JwtAuthticationFilter extends OncePerRequestFilter {
    @Resource
    private UserService userService;
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String requestUri = request.getRequestURI();
        // 公开接口同时按 HTTP 方法和路径判断，避免把同一路径的写操作放行。
        return SecurityConfig.isPublicRequest(request.getMethod(), requestUri);
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return true;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain chain)
            throws ServletException, IOException {
        /*
         * 1. 从请求头提取 Token
         */
        String token = JwtTokenUtil.extractTokenFromRequest(request);
        if (!StringUtils.hasText(token)) {
            clearSecurityContext();
            ResponseUtil.writeError(
                    response,
                    ResultCode.ACCESS_UNAUTHORIZED
            );
            return;
        }
        /*
         * 2. 验证 Token
         */
        JwtTokenUtil.TokenVerificationResult validationResult = JwtTokenUtil.validateToken(token);
        if (validationResult == null || !validationResult.isValid()) {
            clearSecurityContext();
            ResponseUtil.writeError(
                    response,
                    ResultCode.TOKEN_INVALID
            );
            return;
        }
        /*
         * 3. 查询当前用户
         */
        UserLoginResponseDTO.UserDetailResponseDTO user = userService.getUserById(
                        validationResult.getUserId()
                );
        /*
         * 4. 判断用户账号状态
         */
        if (user == null || !UserStatus.NORMAL.getCode().equals(user.getStatus())) {
            clearSecurityContext();
            ResponseUtil.writeError(
                    response,
                    ResultCode.TOKEN_ACCESS_FORBIDDEN
            );
            return;
        }
        /*
         * 5. 创建 Spring Security 身份认证对象
         */
        List<SimpleGrantedAuthority> authorities = Collections.singletonList(
                        new SimpleGrantedAuthority(
                                "ROLE_" +
                                        validationResult.getRoleType()
                        )
                );
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                        validationResult.getUsername(),
                        null,
                        authorities
                );
        /*
         * 6. 保存认证信息
         */
        SecurityContextHolder
                .getContext()
                .setAuthentication(authentication);
        /*
         * 7. 把 Token 放到当前请求中
         */
        request.setAttribute(
                "jwtToken",
                token
        );
        /*
         * 8. Token 验证成功，继续执行后面的请求
         */
        chain.doFilter(request, response
        );
    }
    // 清理Spring Security上下文
    private void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }
}
