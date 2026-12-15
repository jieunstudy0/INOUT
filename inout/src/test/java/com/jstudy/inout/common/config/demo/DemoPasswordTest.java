package com.jstudy.inout.common.config.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** 공개 저장소에 적힌 데모 비밀번호로 인터넷에 열린 배포 서버가 켜지지 않게 한다. */
class DemoPasswordTest {

    private static MockEnvironment profiles(String... active) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(active);
        return env;
    }

    @Test
    @DisplayName("로컬은 DEMO_PASSWORD가 없거나 비어 있으면 README의 기본 비밀번호를 쓴다")
    void local_usesReadmeDefault() {
        assertThat(new DemoPassword("", profiles("dev")).value()).isEqualTo("inout1234!");
        assertThat(new DemoPassword(null, profiles("local")).value()).isEqualTo("inout1234!");
        assertThat(new DemoPassword("로컬용-다른값", profiles("dev")).value()).isEqualTo("로컬용-다른값");
    }

    @Test
    @DisplayName("운영(prod)에서는 DEMO_PASSWORD가 없거나 공개된 기본값이면 켜지지 않는다")
    void prod_refusesPublicDefault() {
        assertThatThrownBy(() -> new DemoPassword("", profiles("prod", "demo")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("DEMO_PASSWORD");
        assertThatThrownBy(() -> new DemoPassword("inout1234!", profiles("prod", "demo")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("운영(prod)에서 DEMO_PASSWORD를 따로 정하면 그 값을 쓴다")
    void prod_usesConfiguredPassword() {
        assertThat(new DemoPassword("배포-서버-전용", profiles("prod", "demo")).value()).isEqualTo("배포-서버-전용");
    }
}
