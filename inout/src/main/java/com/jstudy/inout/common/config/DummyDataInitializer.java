package com.jstudy.inout.common.config;

import com.jstudy.inout.common.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 서버를 켤 때 데모 데이터를 만든다 — DB가 비어 있을 때(사용자가 한 명도 없을 때)만.
 * 이미 데이터가 있으면 건드리지 않는다. 화면에서 가입·승인·수정한 내용이 재시작 때 지워지지 않게 하기 위해서다.
 * 데모 데이터를 처음 상태로 되돌리려면 POST /api/dummy/reset 을 쓴다.
 */
@Slf4j
@Component
@Profile({"local", "demo", "dev"})
@RequiredArgsConstructor
public class DummyDataInitializer implements CommandLineRunner {

    private final DummyDataService dummyDataService;
    private final UserRepository userRepository;

    @Override
    public void run(String... args) {
        long userCount = userRepository.count();
        if (userCount > 0) {
            log.info("[데모 데이터] 기존 데이터가 있어(사용자 {}명) 새로 만들지 않습니다. 처음 상태로 되돌리려면 POST /api/dummy/reset", userCount);
            return;
        }

        log.info("[데모 데이터] DB가 비어 있어 데모 데이터를 새로 만듭니다.");
        dummyDataService.clearAllData(); // 사용자 외 테이블에 남은 찌꺼기 정리
        dummyDataService.generateDummyData();
        dummyDataService.settleDemoNotifications();
    }
}
