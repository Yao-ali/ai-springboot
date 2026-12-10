package org.example.aispingboot.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.DTO.command.EmotionDiaryCreateDTO;
import org.example.aispingboot.DTO.query.EmotionDiaryQueryDTO;
import org.example.aispingboot.DTO.response.EmotionDiaryResponseDTO;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.common.ResultCode;
import org.example.aispingboot.enumClass.UserType;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.service.EmotionDiaryService;
import org.example.aispingboot.util.JwtTokenUtil;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/emotion-diary")
@RequiredArgsConstructor
public class EmotionDiaryController {
    private final EmotionDiaryService emotionDiaryService;

    @PostMapping
    public Result<EmotionDiaryResponseDTO> createDiary(
            @Valid @RequestBody EmotionDiaryCreateDTO createDTO) {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        return Result.ok(emotionDiaryService.createDiary(
                currentUser.getUserId(),
                createDTO
        ));
    }

    @GetMapping("/page")
    public Result<IPage<EmotionDiaryResponseDTO>> getUserDiaryPage(
            @Valid @ModelAttribute EmotionDiaryQueryDTO queryDTO) {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        return Result.ok(emotionDiaryService.getUserDiaryPage(
                currentUser.getUserId(),
                queryDTO
        ));
    }

    @GetMapping("/{id}")
    public Result<EmotionDiaryResponseDTO> getUserDiaryDetail(@PathVariable Long id) {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        return Result.ok(emotionDiaryService.getUserDiaryDetail(
                id,
                currentUser.getUserId()
        ));
    }

    @DeleteMapping("/{id}")
    public Result<String> deleteUserDiary(@PathVariable Long id) {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        emotionDiaryService.deleteUserDiary(id, currentUser.getUserId());
        return Result.ok("删除成功");
    }

    @GetMapping("/admin/page")
    public Result<IPage<EmotionDiaryResponseDTO>> getAdminDiaryPage(
            @Valid @ModelAttribute EmotionDiaryQueryDTO queryDTO) {
        JwtTokenUtil.TokenVerificationResult admin = requireAdmin();
        return Result.ok(emotionDiaryService.getAdminDiaryPage(
                admin.getRoleType(),
                queryDTO
        ));
    }

    @DeleteMapping("/admin/{id}")
    public Result<String> deleteAdminDiary(@PathVariable Long id) {
        JwtTokenUtil.TokenVerificationResult admin = requireAdmin();
        emotionDiaryService.deleteAdminDiary(id, admin.getRoleType());
        return Result.ok("删除成功");
    }

    private JwtTokenUtil.TokenVerificationResult requireCurrentUser() {
        JwtTokenUtil.TokenVerificationResult currentUser =
                JwtTokenUtil.validateToken(JwtTokenUtil.getCurrentToken());
        if (currentUser == null || !currentUser.isValid()) {
            throw new BusinessException(ResultCode.UNAUTHORIZED.getMsg());
        }
        return currentUser;
    }

    private JwtTokenUtil.TokenVerificationResult requireAdmin() {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        if (!UserType.ADMIN.getCode().equals(currentUser.getRoleType())) {
            throw new BusinessException("无权访问管理员接口");
        }
        return currentUser;
    }
}
