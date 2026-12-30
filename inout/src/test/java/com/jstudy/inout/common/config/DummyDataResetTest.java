package com.jstudy.inout.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.willThrow;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.config.demo.DemoDataGenerator;
import com.jstudy.inout.common.mail.config.MailComponent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

/** 데모 데이터를 새로 만들다 실패하면 지운 것까지 되돌린다 (계정도 없는 빈 사이트가 남지 않게). */
@SpringBootTest(properties = "app.upload.path=build/tmp/demo-uploads")
@ActiveProfiles({"test", "demo"})
@DirtiesContext
class DummyDataResetTest {

    @MockBean private DummyDataInitializer initializer;   // 서버를 켤 때 데모 데이터를 만들지 않게
    @MockBean private MailComponent mailComponent;
    @MockBean private DemoDataGenerator generator;
    @Autowired private DummyDataService dummyDataService;
    @Autowired private StoreRepository storeRepository;

    private Store store;

    @AfterEach
    void tearDown() {
        storeRepository.findById(store.getId()).ifPresent(storeRepository::delete);
    }

    @Test
    @DisplayName("만들기가 실패하면 원래 데이터가 그대로 남는다")
    void failedReset_keepsData() {
        store = storeRepository.save(Store.builder().name("되돌림 확인 매장").address("서울").build());
        willThrow(new IllegalStateException("만들기 실패")).given(generator).generate();

        assertThatThrownBy(() -> dummyDataService.reset()).hasMessage("만들기 실패");

        assertThat(storeRepository.existsById(store.getId())).isTrue();
    }
}
