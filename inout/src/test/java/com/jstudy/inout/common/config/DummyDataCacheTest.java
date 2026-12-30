package com.jstudy.inout.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import com.jstudy.inout.notification.repository.NotificationRepository;
import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 데모 데이터를 새로 만든 뒤 캐시에 남은 지운 데이터를 보여 주지 않는다. */
class DummyDataCacheTest {

    private static final List<String> CACHES = List.of(CacheConfig.STOCK_ALERTS, CacheConfig.DASHBOARD_SUMMARY);

    @Configuration
    @EnableCaching(proxyTargetClass = true)
    static class Config {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(CACHES.toArray(String[]::new));
        }

        @Bean
        DummyDataService dummyDataService() throws Exception {
            Constructor<?> constructor = DummyDataService.class.getDeclaredConstructors()[0];
            Object[] mocks = Arrays.stream(constructor.getParameterTypes()).map(type -> {
                Object mock = Mockito.mock(type);
                if (mock instanceof NotificationRepository notifications) {
                    given(notifications.count()).willReturn(1L);
                }
                return mock;
            }).toArray();
            return (DummyDataService) constructor.newInstance(mocks);
        }
    }

    @Test
    @DisplayName("초기화 뒤에는 재고 알림·대시보드 캐시가 비어 있다")
    void cachesAreClearedAfterReset() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Config.class)) {
            CacheManager caches = context.getBean(CacheManager.class);
            CACHES.forEach(name -> caches.getCache(name).put("all", "예전 값"));

            context.getBean(DummyDataService.class).settleDemoNotifications();

            assertThat(CACHES).allSatisfy(name -> assertThat(caches.getCache(name).get("all")).isNull());
        }
    }
}
