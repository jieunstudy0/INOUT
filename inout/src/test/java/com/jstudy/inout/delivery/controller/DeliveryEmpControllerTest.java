package com.jstudy.inout.delivery.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.config.handler.GlobalExceptionHandler;
import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.service.DeliveryViewService;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DeliveryEmpController.class)
@Import(GlobalExceptionHandler.class)
@AutoConfigureMockMvc(addFilters = false)
class DeliveryEmpControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockBean private DeliveryViewService deliveryViewService;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("우리 매장 배송 목록 - 로그인한 직원의 매장 id로 조회하고 receiptPending을 내려준다")
    void storeList_usesLoginStore() throws Exception {
        login(User.builder().id(7L).email("emp5@test.com").name("직원5")
                .store(Store.builder().id(10L).name("합정점").address("서울").build()).build());
        DeliveryDto.ListItem item = DeliveryDto.ListItem.builder()
                .deliveryId(1L).orderId(100L).status(DeliveryStatus.SHIPPING).receiptPending(true).build();
        given(deliveryViewService.getStoreDeliveryList(eq(10L), isNull(), any()))
                .willReturn(new PageImpl<>(List.of(item), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/emp/deliveries/store"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.content[0].orderId").value(100))
                .andExpect(jsonPath("$.body.content[0].receiptPending").value(true));
    }

    @Test
    @DisplayName("우리 매장 배송 목록 - 소속 매장이 없으면 STORE_REQUIRED, 조회하지 않는다")
    void storeList_requiresStore() throws Exception {
        login(User.builder().id(7L).email("emp5@test.com").name("직원5").build());

        mockMvc.perform(get("/api/emp/deliveries/store"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.header.resultCode").value("STORE_REQUIRED"));
        verify(deliveryViewService, never()).getStoreDeliveryList(any(), any(), any());
    }

    @Test
    @DisplayName("우리 매장 배송 상세 - 로그인한 직원의 매장 id로 조회한다. 소속 매장이 없으면 거절")
    void storeDetail_usesLoginStore() throws Exception {
        login(User.builder().id(7L).email("emp5@test.com").name("직원5")
                .store(Store.builder().id(10L).name("합정점").address("서울").build()).build());
        given(deliveryViewService.getStoreDeliveryDetail(10L, 100L))
                .willReturn(com.jstudy.inout.delivery.dto.DeliveryDetailDto.builder().orderId(100L).receiptPending(true).build());

        mockMvc.perform(get("/api/emp/deliveries/store/100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.orderId").value(100))
                .andExpect(jsonPath("$.body.receiptPending").value(true));

        login(User.builder().id(7L).email("emp5@test.com").name("직원5").build());
        mockMvc.perform(get("/api/emp/deliveries/store/100"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.header.resultCode").value("STORE_REQUIRED"));
    }

    private static void login(User user) {
        CustomUserDetails details = new CustomUserDetails(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, "", details.getAuthorities()));
    }
}
