package com.jstudy.inout.common.auth.service;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    /** 이미 로그인한 사람의 토큰을 확인할 때 쓴다. 잠기거나 재직 중이 아니면 바로 막는다. */
    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        CustomUserDetails account = loadAccount(email);
        requireNotLocked(account);
        requireLoginAllowed(account);
        return account;
    }

    /** 상태를 보지 않고 계정만 찾는다. 로그인은 비밀번호를 확인한 뒤에 상태를 본다 (SecurityConfig). */
    public CustomUserDetails loadAccount(String email) throws UsernameNotFoundException {
        return userRepository.findByEmail(email)
                .map(CustomUserDetails::new)
                .orElseThrow(() -> new UsernameNotFoundException(
                        "해당 이메일로 가입된 사용자를 찾을 수 없습니다: " + email));
    }

    public void requireNotLocked(UserDetails account) {
        if (!account.isAccountNonLocked()) {
            throw new LockedException("계정이 잠겼습니다. 관리자에게 문의해주세요.");
        }
    }

    /** 승인 대기·휴직·퇴사·삭제된 계정이면 이유를 담아 막는다. */
    public void requireLoginAllowed(UserDetails account) {
        User user = ((CustomUserDetails) account).getUser();
        UserStatus status = user.getStatus() != null ? user.getStatus() : UserStatus.ACTIVE;
        if (!status.allowsLogin() || user.isDeleted()) {
            String message = switch (status) {
                case ON_LEAVE -> "휴직 상태의 계정입니다. 점주·관리자에게 문의해 주세요.";
                case RESIGNED -> "퇴사 처리된 계정입니다. 로그인이 불가합니다.";
                case PENDING -> "가입 승인 대기 중입니다. 본사에서 승인하면 로그인할 수 있습니다.";
                default -> "비활성 계정입니다. 로그인이 불가합니다.";
            };
            throw new DisabledException(message);
        }
    }
}
