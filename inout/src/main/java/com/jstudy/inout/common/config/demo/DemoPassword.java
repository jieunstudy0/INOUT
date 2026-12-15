package com.jstudy.inout.common.config.demo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * 데모 계정(admin1·owner1~5·emp1~20)의 비밀번호.
 *
 * 로컬은 README에 적힌 {@value #LOCAL_DEFAULT}를 쓴다. 이 값은 공개 저장소에 있으므로,
 * 인터넷에 열린 배포 서버(prod + demo)에서는 .env의 DEMO_PASSWORD로 다른 값을 정해야 한다.
 * 정하지 않았거나 공개된 기본값 그대로면 앱이 켜지지 않는다 — 누구나 본사 관리자로 로그인할 수 있게 되는 것을 막는다.
 */
@Component
@Profile({"local", "demo", "dev"})
public class DemoPassword {

    static final String LOCAL_DEFAULT = "inout1234!";

    private final String value;

    public DemoPassword(@Value("${DEMO_PASSWORD:}") String configured, Environment env) {
        String value = configured == null || configured.isBlank() ? LOCAL_DEFAULT : configured;
        if (env.acceptsProfiles(Profiles.of("prod")) && LOCAL_DEFAULT.equals(value)) {
            throw new IllegalStateException(
                    "운영(prod)에서 데모 데이터를 쓰려면 .env의 DEMO_PASSWORD에 공개 저장소에 없는 비밀번호를 정하세요.");
        }
        this.value = value;
    }

    public String value() {
        return value;
    }
}
