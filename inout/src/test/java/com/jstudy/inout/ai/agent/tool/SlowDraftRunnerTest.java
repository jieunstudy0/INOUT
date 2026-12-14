package com.jstudy.inout.ai.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SlowDraftRunnerTest {

    private final SlowDraftRunner runner = new SlowDraftRunner();

    @AfterEach
    void stop() {
        runner.stop();
    }

    @Test
    @DisplayName("시간이 지나면 먼저 답하되 하던 일은 끝낸다. 그동안 같은 일은 또 시작하지 않는다")
    void answersFirstAndFinishesLater() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);

        assertThat(runner.run("a", () -> {
            await(release);
            finished.countDown();
            return 1;
        }, Duration.ofMillis(50))).isEmpty();
        assertThat(runner.run("a", () -> 2, Duration.ofSeconds(5))).isEmpty();
        assertThat(runner.run("b", () -> 3, Duration.ofSeconds(5))).contains(3);

        release.countDown();
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("실패한 이유를 그대로 알리고, 다음에 다시 할 수 있다")
    void passesFailure() {
        assertThatThrownBy(() -> runner.run("a", () -> {
            throw new InoutException(ErrorCode.AI_NOT_CONFIGURED);
        }, Duration.ofSeconds(5))).isInstanceOfSatisfying(InoutException.class,
                e -> assertThat(e.getCode()).isEqualTo(ErrorCode.AI_NOT_CONFIGURED));
        assertThat(runner.run("a", () -> 2, Duration.ofSeconds(5))).contains(2);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
