package org.example.aispingboot.service;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.entity.User;
import org.example.aispingboot.enumClass.UserType;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.mapper.UserMapper;
import org.example.aispingboot.util.JwtTokenUtil;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class KnowledgeAccessService {
    private final UserMapper userMapper;

    public boolean isCurrentAdmin(HttpServletRequest request) {
        User user = getOptionalCurrentUser(request);
        return user != null && UserType.ADMIN.getCode().equals(user.getUserType());
    }

    public User requireAdmin(HttpServletRequest request) {
        User user = getOptionalCurrentUser(request);
        if (user == null || !UserType.ADMIN.getCode().equals(user.getUserType())) {
            throw new BusinessException("无权访问管理员接口");
        }
        return user;
    }

    private User getOptionalCurrentUser(HttpServletRequest request) {
        String token = JwtTokenUtil.extractTokenFromRequest(request);
        if (!StringUtils.hasText(token)) {
            return null;
        }

        JwtTokenUtil.TokenVerificationResult tokenInfo = JwtTokenUtil.validateToken(token);
        if (tokenInfo == null || !tokenInfo.isValid()) {
            return null;
        }

        User user = userMapper.selectById(tokenInfo.getUserId());
        if (user == null || !user.isActive()) {
            return null;
        }
        return user;
    }
}
