package com.jstudy.inout.notification.push;

import com.zerodeplibs.webpush.httpclient.StandardHttpClientRequestPreparer;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 내용을 암호화해 브라우저 회사의 서버로 보낸다. 그 서버가 기기에 전달한다. */
@Component
@RequiredArgsConstructor
public class PushClient {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    /** 다른 주소로 넘기는 응답은 따라가지 않는다 (허용한 주소에만 접속한다) */
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
    private final PushKeys keys;

    /** 문제가 생겼을 때 브라우저 회사가 연락할 곳. 규격상 mailto: 또는 https 주소여야 한다 */
    @Value("${push.contact:https://localhost}")
    private String contact = "https://localhost";

    /** @return 응답 번호. 201이면 받은 것이고, 404·410이면 기기가 알림을 끈 것이다 */
    public int send(PushSubscription device, String json) throws IOException, InterruptedException {
        HttpRequest request = prepare(device, json);
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    HttpRequest prepare(PushSubscription device, String json) {
        var target = new com.zerodeplibs.webpush.PushSubscription();
        var targetKeys = new com.zerodeplibs.webpush.PushSubscription.Keys();
        targetKeys.setP256dh(device.getP256dh());
        targetKeys.setAuth(device.getAuth());
        target.setEndpoint(device.getEndpoint());
        target.setKeys(targetKeys);
        return StandardHttpClientRequestPreparer.getBuilder()
                .pushSubscription(target)
                .vapidJWTExpiresAfter(15, TimeUnit.MINUTES)
                .vapidJWTSubject(contact)
                .pushMessage(json)
                .ttl(1, TimeUnit.DAYS)   // 휴대폰이 꺼져 있으면 하루까지 기다렸다가 전달한다
                .urgencyHigh()
                .build(keys.keyPair())
                .toRequestBuilder()
                .timeout(TIMEOUT)
                .build();
    }
}
