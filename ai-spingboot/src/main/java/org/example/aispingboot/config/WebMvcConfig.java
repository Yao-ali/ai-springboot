package org.example.aispingboot.config;

import lombok.RequiredArgsConstructor;
import org.example.aispingboot.redis.AiChatRateLimitInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {
    private final AiChatRateLimitInterceptor aiChatRateLimitInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(aiChatRateLimitInterceptor)
                .addPathPatterns("/api/psychological-chat/stream");
    }
}
