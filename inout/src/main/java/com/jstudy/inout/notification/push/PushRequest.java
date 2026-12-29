package com.jstudy.inout.notification.push;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class PushRequest {

    private PushRequest() {
    }

    /** 브라우저가 준 기기 정보. p256dh는 65바이트, auth는 16바이트를 base64url로 적은 값이다 */
    public record Subscribe(
            @NotBlank @Size(max = PushSubscription.ENDPOINT_MAX) String endpoint,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{87}=?") String p256dh,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{22}(==)?") String auth) {
    }

    public record Unsubscribe(@NotBlank @Size(max = PushSubscription.ENDPOINT_MAX) String endpoint) {
    }
}
