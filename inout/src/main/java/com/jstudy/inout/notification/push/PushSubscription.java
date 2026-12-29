package com.jstudy.inout.notification.push;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 휴대폰 알림을 켠 기기(브라우저) 하나. 주소(endpoint)는 브라우저 회사가 기기마다 하나씩 준다.
 * 같은 기기에서 다른 사람이 로그인하면 주인(userId)만 바뀐다 → 앞사람의 알림이 뒷사람 화면에 뜨지 않는다.
 */
@Entity
@Table(name = "push_subscription", indexes = @Index(name = "idx_push_subscription_user", columnList = "user_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PushSubscription {

    public static final int ENDPOINT_MAX = 700;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "push_subscription_id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "endpoint", nullable = false, unique = true, length = ENDPOINT_MAX)
    private String endpoint;

    /** 내용을 이 기기만 풀 수 있게 암호화할 때 쓰는 기기의 공개 키와 비밀값 */
    @Column(name = "p256dh", nullable = false, length = 120)
    private String p256dh;

    @Column(name = "auth", nullable = false, length = 40)
    private String auth;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
