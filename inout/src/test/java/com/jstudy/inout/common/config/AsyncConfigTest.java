package com.jstudy.inout.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class AsyncConfigTest {

    @Test
    @DisplayName("한 번에 알림이 1,000건 몰려도 버리지 않고 모두 처리한다")
    void burstIsNotRejected() throws InterruptedException {
        ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) new AsyncConfig().applicationTaskExecutor();
        int burst = 1_000;
        CountDownLatch open = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(burst);
        try {
            // 앞의 일이 끝나지 않은 채 계속 들어오는 상황. 자리가 모자라면 execute가 TaskRejectedException을 던진다
            for (int i = 0; i < burst; i++) {
                executor.execute(() -> {
                    try {
                        open.await();
                        done.countDown();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            open.countDown();
            assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            open.countDown();
            executor.shutdown();
        }
    }
}
