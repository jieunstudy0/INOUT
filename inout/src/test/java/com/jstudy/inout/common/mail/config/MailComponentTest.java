package com.jstudy.inout.common.mail.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessagePreparator;

/** 데모 계정(@test.com)은 실제로 있는 남의 도메인이라, 메일을 켜도 그 주소로는 나가지 않아야 한다. */
class MailComponentTest {

    private final JavaMailSender sender = mock(JavaMailSender.class);
    private final MailComponent mail = new MailComponent(sender);

    private boolean sendTo(String email) {
        return mail.send("from@example.com", "INOUT", email, "받는 사람", "제목", "내용");
    }

    @ParameterizedTest
    @ValueSource(strings = {"emp15@test.com", "OWNER1@TEST.COM", " admin1@test.com "})
    @DisplayName("데모 주소로는 메일을 보내지 않는다")
    void demoAddress_isSkipped(String email) {
        assertThat(sendTo(email)).isFalse();
        verify(sender, never()).send(any(MimeMessagePreparator.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"someone@example.com", "someone@mytest.com", "test.com@example.com"})
    @DisplayName("실제 주소로는 보낸다 (이름이 비슷한 도메인도 막지 않는다)")
    void realAddress_isSent(String email) {
        assertThat(sendTo(email)).isTrue();
        verify(sender).send(any(MimeMessagePreparator.class));
    }

    @Test
    @DisplayName("데모 직원의 발주 상태가 바뀌어도 메일이 나가지 않는다")
    void orderMail_toDemoUser_isSkipped() {
        User demo = mock(User.class);
        when(demo.getEmail()).thenReturn("emp15@test.com");
        OrderRequest order = mock(OrderRequest.class);
        when(order.getRequestUser()).thenReturn(demo);
        when(order.getStatus()).thenReturn(OrderStatus.APPROVED);

        mail.sendOrderStateEmail(order);

        verify(order).getRequestUser();
        verify(sender, never()).send(any(MimeMessagePreparator.class));
    }
}
