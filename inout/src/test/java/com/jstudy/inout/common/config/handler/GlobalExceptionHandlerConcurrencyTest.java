package com.jstudy.inout.common.config.handler;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 동시에 처리하다 DB가 한쪽을 취소하면 서버 오류(500)가 아니라 "다시 시도" 안내(409)로 나간다 */
class GlobalExceptionHandlerConcurrencyTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Failing())
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    @DisplayName("교착 상태·잠금 실패와 버전 충돌은 모두 409 CONCURRENCY_ERROR")
    void conflict409() throws Exception {
        for (String url : new String[] {"/deadlock", "/version"}) {
            mvc.perform(get(url)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.header.resultCode").value("CONCURRENCY_ERROR"));
        }
    }

    @RestController
    static class Failing {
        @GetMapping("/deadlock")
        void deadlock() {
            throw new CannotAcquireLockException("Deadlock found when trying to get lock");
        }

        @GetMapping("/version")
        void version() {
            throw new ObjectOptimisticLockingFailureException("Item", 1L);
        }
    }
}
