package org.example.aispingboot.redis;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.DispatcherType;
import org.example.aispingboot.util.JwtTokenUtil;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiChatRateLimitInterceptorTests {
    @Test
    void returnsHttp429WithoutTreatingRateLimitAsAuthenticationFailure() throws Exception {
        AiChatRateLimiter limiter = mock(AiChatRateLimiter.class);
        AiChatRateLimitInterceptor interceptor = new AiChatRateLimitInterceptor(limiter);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        StringWriter responseBody = new StringWriter();
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(request.getMethod()).thenReturn("POST");
        when(request.getAttribute("jwtToken")).thenReturn("valid-token");
        when(response.getWriter()).thenReturn(new PrintWriter(responseBody));
        when(limiter.isAllowed(12L)).thenReturn(false);
        JwtTokenUtil.TokenVerificationResult user =
                new JwtTokenUtil.TokenVerificationResult(12L, "user", 1, true);

        boolean allowed;
        try (MockedStatic<JwtTokenUtil> jwt = mockStatic(JwtTokenUtil.class)) {
            jwt.when(() -> JwtTokenUtil.validateToken("valid-token")).thenReturn(user);
            allowed = interceptor.preHandle(request, response, new Object());
        }

        assertThat(allowed).isFalse();
        verify(response).setStatus(429);
        assertThat(responseBody.toString())
                .contains("\"code\":\"429\"")
                .contains("请求过于频繁，请稍后再试");
    }

    @Test
    void asyncDispatchDoesNotIncrementRateLimitAgain() {
        AiChatRateLimiter limiter = mock(AiChatRateLimiter.class);
        AiChatRateLimitInterceptor interceptor = new AiChatRateLimitInterceptor(limiter);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getDispatcherType()).thenReturn(DispatcherType.ASYNC);
        when(request.getMethod()).thenReturn("POST");

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
        verifyNoInteractions(limiter);
    }
}
