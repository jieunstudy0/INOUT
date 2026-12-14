package com.jstudy.inout.common.auth.service;

import com.jstudy.inout.common.auth.dto.SocialOnboardingRequest;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.RefreshTokenRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 소셜 로그인으로 처음 들어온 사람(ROLE_GUEST)의 가입 신청.
 * 이메일 가입과 똑같이 본사 승인을 받아야 로그인할 수 있으므로, 여기서는 로그인 토큰을 주지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SocialOnboardingService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final SignupRequestService signupRequestService;

    @Transactional
    public void complete(Long userId, SocialOnboardingRequest req) {
        // 1) 검사 (사용자 행을 잠그므로 두 번 눌러도 한 번만 접수된다)
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        boolean guest = user.getUserRoles().stream().anyMatch(ur -> "ROLE_GUEST".equals(ur.getRole().getRoleName()));
        if (!guest) {
            throw new InoutException(ErrorCode.ALREADY_COMPLETED);
        }
        SignupRequestService.Choice choice = signupRequestService.resolve(req.role(), req.storeId(), req.hireDate());

        // 2) 반영
        user.completeSocialOnboarding(req.name().trim(), req.phone(), req.birthday());
        signupRequestService.submit(user, choice);
        refreshTokenRepository.deleteByUser_Id(userId); // 가입 정보를 넣는 동안만 쓰던 임시 로그인을 끝낸다
        log.info("[소셜 가입 신청] userId={}, provider={}, role={}", userId, user.getProvider(), choice.role());
    }
}
