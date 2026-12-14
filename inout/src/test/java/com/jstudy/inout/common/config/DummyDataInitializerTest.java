package com.jstudy.inout.common.config;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;

import com.jstudy.inout.common.auth.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 서버 시작 때 데모 데이터는 DB가 비어 있을 때만 만든다 (가입·승인 내역이 재시작 때 지워지지 않게). */
@ExtendWith(MockitoExtension.class)
class DummyDataInitializerTest {

    @Mock private DummyDataService dummyDataService;
    @Mock private UserRepository userRepository;
    @InjectMocks private DummyDataInitializer initializer;

    @Test
    @DisplayName("사용자가 한 명이라도 있으면 데이터를 지우지도 만들지도 않는다")
    void skip_whenUsersExist() {
        given(userRepository.count()).willReturn(28L);

        initializer.run();

        verifyNoInteractions(dummyDataService);
    }

    @Test
    @DisplayName("DB가 비어 있으면 정리 → 생성 → 알림 정리 순서로 데모 데이터를 만든다")
    void seed_whenEmpty() {
        given(userRepository.count()).willReturn(0L);

        initializer.run();

        InOrder order = inOrder(dummyDataService);
        order.verify(dummyDataService).clearAllData();
        order.verify(dummyDataService).generateDummyData();
        order.verify(dummyDataService).settleDemoNotifications();
    }
}
