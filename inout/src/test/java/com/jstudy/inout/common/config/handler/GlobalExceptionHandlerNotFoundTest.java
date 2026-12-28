package com.jstudy.inout.common.config.handler;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** 없는 주소의 404는 예전에 본문이 비어 있어, 다른 실패와 모양이 달랐다. */
class GlobalExceptionHandlerNotFoundTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Sample())
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    @DisplayName("없는 주소는 404 ENDPOINT_NOT_FOUND를 공통 모양으로 답한다")
    void hasSameShape() throws Exception {
        mvc.perform(get("/missing")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.header.resultCode").value("ENDPOINT_NOT_FOUND"))
                .andExpect(jsonPath("$.header.status").value(404));
    }

    @Test
    @DisplayName("이미지만 받겠다는 요청이어도 404가 다른 상태로 바뀌지 않는다")
    void imageRequestStaysNotFound() throws Exception {
        mvc.perform(get("/missing").accept(MediaType.IMAGE_PNG)).andExpect(status().isNotFound());
    }

    @RestController
    static class Sample {
        @GetMapping("/missing")
        String missing() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "missing");
        }
    }
}
