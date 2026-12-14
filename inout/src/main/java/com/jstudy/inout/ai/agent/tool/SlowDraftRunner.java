package com.jstudy.inout.ai.agent.tool;

import com.jstudy.inout.common.exception.InoutException;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 안에서 AI를 또 부르는 오래 걸리는 초안을 정해진 시간까지만 기다린다.
 * 시간이 지나도 하던 일은 끝까지 하고 저장한다. 실패한 것이 아니므로 도구는 "아직 만드는 중"이라고 알려야 한다.
 */
@Slf4j
@Component
public class SlowDraftRunner {

    private static final Duration WAIT = Duration.ofSeconds(35);

    private final ExecutorService workers = Executors.newFixedThreadPool(4, work -> {
        Thread thread = new Thread(work, "agent-draft");
        thread.setDaemon(true);
        return thread;
    });
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    /** @return 시간 안에 끝나지 않았거나 같은 일이 이미 돌고 있으면 빈 값 */
    public <T> Optional<T> run(String key, Supplier<T> work) {
        return run(key, work, WAIT);
    }

    <T> Optional<T> run(String key, Supplier<T> work, Duration wait) {
        if (!running.add(key)) {
            return Optional.empty();   // 기다리다 다시 물으면 같은 초안이 두 벌 생긴다
        }
        Future<T> result = workers.submit(() -> {
            try {
                return work.get();
            } catch (RuntimeException e) {
                log.warn("[AI 에이전트] 초안을 만들지 못했습니다. {} cause={}", key, e.getMessage());   // 기다리는 사람이 없을 수도 있어 여기서 남긴다
                throw e;
            } finally {
                running.remove(key);
            }
        });
        try {
            return Optional.of(result.get(wait.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            log.info("[AI 에이전트] 초안이 오래 걸려 먼저 답합니다. {}", key);
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof InoutException known) {
                throw known;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    @PreDestroy
    void stop() {
        workers.shutdown();
    }
}
