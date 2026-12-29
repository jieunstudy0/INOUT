package com.jstudy.inout.notification.push;

import com.zerodeplibs.webpush.VAPIDKeyPair;
import com.zerodeplibs.webpush.VAPIDKeyPairs;
import com.zerodeplibs.webpush.key.PrivateKeySources;
import com.zerodeplibs.webpush.key.PublicKeySources;
import java.util.Arrays;
import java.util.Base64;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * "이 서버가 보낸 알림"임을 증명하는 열쇠(VAPID). 비어 있으면 휴대폰 알림만 꺼지고 나머지는 그대로 동작한다.
 *
 * <p>openssl이 만든 개인 키(PKCS#8 DER, base64)는 끝 65바이트가 짝이 되는 공개 키다.
 * 설정을 하나만 받아 두 값의 짝이 어긋날 일을 없앤다. 만드는 방법은 .env.example에 있다.
 */
@Slf4j
@Component
public class PushKeys {

    private static final int PUBLIC_KEY_BYTES = 65;
    private static final byte UNCOMPRESSED = 0x04;

    private final VAPIDKeyPair keyPair;

    public PushKeys(@Value("${push.vapid-private-key:}") String privateKey) {
        this.keyPair = privateKey.isBlank() ? null : read(privateKey.trim());
        log.info("[휴대폰 알림] {}", keyPair == null ? "열쇠가 없어 보내지 않습니다." : "보낼 준비가 됐습니다.");
    }

    public boolean isReady() {
        return keyPair != null;
    }

    public VAPIDKeyPair keyPair() {
        return keyPair;
    }

    /** 브라우저에 주는 공개 키. 휴대폰 알림을 쓰지 않으면 null */
    public String publicKey() {
        return isReady() ? keyPair.extractPublicKeyInUncompressedFormAsString() : null;
    }

    private static VAPIDKeyPair read(String base64) {
        try {
            byte[] der = Base64.getDecoder().decode(base64);
            byte[] publicKey = Arrays.copyOfRange(der, der.length - PUBLIC_KEY_BYTES, der.length);
            if (publicKey[0] != UNCOMPRESSED) {
                throw new IllegalArgumentException("공개 키가 들어 있지 않음");
            }
            return VAPIDKeyPairs.of(PrivateKeySources.ofPKCS8Bytes(der), PublicKeySources.ofUncompressedBytes(publicKey));
        } catch (RuntimeException e) {
            // 원래 예외에는 키 내용이 섞일 수 있어 이어 붙이지 않는다
            throw new IllegalStateException("push.vapid-private-key(VAPID_PRIVATE_KEY) 값이 올바르지 않습니다. .env.example의 만드는 방법을 확인해 주세요.");
        }
    }
}
