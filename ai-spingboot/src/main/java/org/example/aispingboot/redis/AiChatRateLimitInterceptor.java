package org.example.aispingboot.redis;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.DispatcherType;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.util.JwtTokenUtil;
import org.example.aispingboot.util.ResponseUtil;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
@RequiredArgsConstructor
public class AiChatRateLimitInterceptor implements HandlerInterceptor {
    private final AiChatRateLimiter rateLimiter;

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler) {
        if (request.getDispatcherType() != DispatcherType.REQUEST
                || !HttpMethod.POST.matches(request.getMethod())) {
            return true;
        }

        Object requestToken = request.getAttribute("jwtToken");
        JwtTokenUtil.TokenVerificationResult currentUser = requestToken instanceof String token
                ? JwtTokenUtil.validateToken(token)
                : null;
        if (currentUser == null || !currentUser.isValid()) {
            return true;
        }

        if (rateLimiter.isAllowed(currentUser.getUserId())) {
            return true;
        }
        ResponseUtil.writeTooManyRequests(response, "请求过于频繁，请稍后再试");
        return false;
    }
}
