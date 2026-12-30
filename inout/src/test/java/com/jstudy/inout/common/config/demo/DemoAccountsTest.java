package com.jstudy.inout.common.config.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jstudy.inout.common.exception.InoutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** README에 공개한 데모 계정만 지키고, 일반 가입 계정과 데모가 아닌 서버는 그대로 둔다. */
class DemoAccountsTest {

    private static DemoAccounts on(String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return new DemoAccounts(env);
    }

    @Test
    @DisplayName("배포 데모 서버에서는 데모 계정의 비밀번호를 바꿀 수 없다")
    void demoServer_protectsDemoAccounts() {
        DemoAccounts accounts = on("prod", "demo");

        assertThat(accounts.isShared("admin1@test.com")).isTrue();
        assertThat(accounts.isShared(" Owner1@TEST.com ")).as("대소문자·빈칸이 달라도 같은 계정").isTrue();
        assertThatThrownBy(() -> accounts.requirePasswordChangeable("emp5@test.com"))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("DEMO_PASSWORD_LOCKED");
    }

    @Test
    @DisplayName("일반 가입 계정은 데모 서버에서도 보호 대상이 아니다")
    void demoServer_leavesRealAccounts() {
        DemoAccounts accounts = on("prod", "demo");

        assertThat(accounts.isShared("user@example.com")).isFalse();
        assertThat(accounts.isShared("a@test.com.example.com")).isFalse();
        assertThat(accounts.isShared(null)).isFalse();
        assertThatCode(() -> accounts.requirePasswordChangeable("user@example.com")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("demo 프로필이 없으면 어떤 계정도 예외로 두지 않는다")
    void otherServers_unchanged() {
        assertThat(on("prod").isShared("admin1@test.com")).isFalse();
        assertThat(on("dev").isShared("admin1@test.com")).isFalse();
    }
}
