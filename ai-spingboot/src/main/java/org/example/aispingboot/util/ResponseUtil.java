package org.example.aispingboot.util;

import cn.hutool.json.JSONUtil;
import jakarta.servlet.http.HttpServletResponse;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.common.ResultCode;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

public class ResponseUtil {
    // 过滤器中的异常响应
    public static void writeError(HttpServletResponse response, ResultCode resultCode) {
        // 根据不同结果码返回不同的响应
        int status = switch (resultCode) {
            case UNAUTHORIZED, ACCESS_UNAUTHORIZED, TOKEN_INVALID, TOKEN_EXPIRED, TOKEN_BLOCKED -> HttpStatus.UNAUTHORIZED.value();
            case TOKEN_ACCESS_FORBIDDEN -> HttpStatus.FORBIDDEN.value();
            default -> HttpStatus.BAD_REQUEST.value();
        };
        writeJsonError(response, status, resultCode.getCode(), resultCode.getMsg());
    }

    public static void writeTooManyRequests(HttpServletResponse response, String message) {
        writeJsonError(response, HttpStatus.TOO_MANY_REQUESTS.value(), "429", message);
    }

    private static void writeJsonError(
            HttpServletResponse response,
            int status,
            String code,
            String message) {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());

        try (PrintWriter writer = response.getWriter()) {
            String jsonResponse = JSONUtil.toJsonStr(Result.error(code, message, null));
            writer.print(jsonResponse);
            writer.flush();
        } catch (IOException e) {
            System.out.println("写入响应失败：" + e.getMessage());
        }
    }
}
