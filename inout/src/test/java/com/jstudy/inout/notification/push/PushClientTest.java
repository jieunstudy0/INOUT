package com.jstudy.inout.notification.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.http.HttpRequest;
import java.security.KeyPair;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

class PushClientTest {

    private static final Base64.Encoder URL = Base64.getUrlEncoder().withoutPadding();

    @Test
    @DisplayName("openssl로 만든 열쇠 하나에서 짝이 맞는 공개 키를 꺼낸다")
    void keys_readOpensslKey() {
        KeyPair pair = TestPushKey.generate();

        PushKeys keys = new PushKeys(TestPushKey.opensslBase64(pair));

        assertThat(keys.isReady()).isTrue();
        assertThat(keys.publicKey()).isEqualTo(URL.encodeToString(TestPushKey.point(pair)));
    }

    @Test
    @DisplayName("열쇠가 없으면 꺼진 상태이고, 잘못된 열쇠면 내용을 드러내지 않고 시작을 막는다")
    void keys_emptyOrBroken() {
        assertThat(new PushKeys("").isReady()).isFalse();
        assertThat(new PushKeys("").publicKey()).isNull();
        assertThatThrownBy(() -> new PushKeys("c2VjcmV0LXZhbHVl"))
                .isInstanceOf(IllegalStateException.class).hasNoCause()
                .hasMessageContaining("VAPID_PRIVATE_KEY").hasMessageNotContaining("c2VjcmV0");
    }

    @Test
    @DisplayName("보내는 요청은 기기 주소로 가고, 내용은 암호화되며, 서버 서명과 보관 시간이 붙는다")
    void prepare_encryptsAndSigns() {
        PushClient client = new PushClient(new PushKeys(TestPushKey.opensslBase64(TestPushKey.generate())));
        PushSubscription device = new PushSubscription();
        ReflectionTestUtils.setField(device, "endpoint", "https://fcm.googleapis.com/fcm/send/abc");
        ReflectionTestUtils.setField(device, "p256dh", URL.encodeToString(TestPushKey.point(TestPushKey.generate())));
        ReflectionTestUtils.setField(device, "auth", URL.encodeToString(new byte[16]));

        HttpRequest request = client.prepare(device, "{\"title\":\"재고 부족\"}");

        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).hasToString("https://fcm.googleapis.com/fcm/send/abc");
        assertThat(request.headers().firstValue("Content-Encoding")).hasValue("aes128gcm");
        assertThat(request.headers().firstValue("TTL")).hasValue("86400");
        assertThat(request.headers().firstValue("Authorization").orElseThrow()).startsWith("vapid t=");
        assertThat(request.timeout()).isPresent();
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "https://fcm.googleapis.com/fcm/send/abc, true",
            "https://updates.push.services.mozilla.com/wpush/v2/abc, true",
            "https://web.push.apple.com/abc, true",
            "https://wns2-pn1p.notify.windows.com/w/?token=abc, true",
            "http://fcm.googleapis.com/fcm/send/abc, false",
            "https://fcm.googleapis.com:8443/abc, false",
            "https://fcm.googleapis.com@127.0.0.1/abc, false",
            "https://fcm.googleapis.com.evil.com/abc, false",
            "https://evilpush.apple.com/abc, false",
            "https://127.0.0.1/abc, false",
            "http://169.254.169.254/latest/meta-data, false",
            "not a url, false"
    })
    @DisplayName("브라우저 회사의 알림 주소만 등록할 수 있다 (서버를 시켜 다른 곳에 접속하게 만들지 못한다)")
    void onlyBrowserVendorsAllowed(String endpoint, boolean allowed) {
        assertThat(PushService.isAllowed(endpoint)).isEqualTo(allowed);
    }
}
