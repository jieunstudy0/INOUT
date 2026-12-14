package com.jstudy.inout.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.payment.entity.ChargeRequest;
import com.jstudy.inout.payment.repository.ChargeRequestRepository;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

/** 점주가 예치금 충전을 신청하면 본사 관리자 모두에게 알림이 가고, 누르면 그 신청 상세로 간다. */
@ExtendWith(MockitoExtension.class)
class ChargeRequestNotifyTest {

    @Mock private ChargeRequestRepository chargeRequestRepository;
    @Mock private UserRepository userRepository;
    @Mock private Notifier notifier;
    @InjectMocks private ChargeService chargeService;

    @Test
    @DisplayName("충전 신청 → 본사(관리자 전체)에 DEPOSIT_CHARGE_REQUESTED 알림, 링크는 그 신청의 상세")
    void requestCharge_notifiesAdmins() {
        Store store = Store.builder().name("강남점").build();
        User owner = User.builder().name("박점주").store(store).build();
        ReflectionTestUtils.setField(owner, "id", 7L);
        when(userRepository.findById(7L)).thenReturn(Optional.of(owner));
        when(chargeRequestRepository.save(any(ChargeRequest.class))).thenAnswer(inv -> {
            ChargeRequest c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", 31L);
            return c;
        });

        chargeService.requestCharge(7L, 500_000L, "  다음 주 원두 발주 ", null);

        ArgumentCaptor<String> title = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Target> target = ArgumentCaptor.forClass(Target.class);
        verify(notifier).send(eq(NotificationType.DEPOSIT_CHARGE_REQUESTED), title.capture(), message.capture(),
                eq(7L), target.capture());
        assertThat(title.getValue()).contains("강남점", "충전 신청");
        assertThat(message.getValue()).isEqualTo("500,000원 · 사유: 다음 주 원두 발주");
        assertThat(target.getValue()).isEqualTo(Target.admins("/admin/deposit/charges/31"));
    }

    @Test
    @DisplayName("사유가 없어 신청이 거절되면 알림도 가지 않는다")
    void invalidRequest_noNotification() {
        try {
            chargeService.requestCharge(7L, 500_000L, " ", null);
        } catch (InoutException expected) {
            // CHARGE_REASON_REQUIRED
        }
        verify(notifier, never()).send(any(), anyString(), anyString(), any(), any(Target[].class));
    }
}
