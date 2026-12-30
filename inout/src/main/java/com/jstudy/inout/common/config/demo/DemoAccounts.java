package com.jstudy.inout.common.config.demo;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.Locale;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * README에 아이디와 비밀번호를 공개한 데모 계정을 여러 사람이 함께 쓸 수 있게 지킨다.
 * 한 사람이 비밀번호를 바꾸거나 여러 번 틀려 계정이 잠기면, 다음 사람이 들어오지 못한다.
 * 배포 서버(demo 프로필)에서만 켜진다. 일반 가입 계정의 잠금 규칙은 그대로다.
 */
@Component
public class DemoAccounts {

    /** 데모 계정의 메일 도메인. 가입하려면 메일 인증이 필요해 다른 사람이 이 주소로 가입할 수 없다 */
    private static final String DOMAIN = "@test.com";

    private final boolean enabled;

    public DemoAccounts(Environment env) {
        this.enabled = env.acceptsProfiles(Profiles.of("demo"));
    }

    public static boolean hasDemoDomain(String email) {
        return email != null && email.trim().toLowerCase(Locale.ROOT).endsWith(DOMAIN);
    }

    /** 함께 쓰는 계정이라 잠그거나 비밀번호를 바꾸면 안 되는지 */
    public boolean isShared(String email) {
        return enabled && hasDemoDomain(email);
    }

    public void requirePasswordChangeable(String email) {
        if (isShared(email)) {
            throw new InoutException(ErrorCode.DEMO_PASSWORD_LOCKED);
        }
    }
}
