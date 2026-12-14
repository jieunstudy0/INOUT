package com.jstudy.inout.request.entity;

import com.jstudy.inout.common.auth.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 수정 요청을 처리하며 한 일 한 줄 (누가, 언제, 무엇을) */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "change_request_log")
public class ChangeRequestLog {

    private static final int MAX = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "log_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id", nullable = false)
    private ChangeRequest request;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id", nullable = false)
    private User actor;

    @Column(nullable = false, length = MAX)
    private String message;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    ChangeRequestLog(ChangeRequest request, User actor, String message) {
        this.request = request;
        this.actor = actor;
        this.message = message.length() > MAX ? message.substring(0, MAX - 1) + "…" : message;
        this.createdAt = LocalDateTime.now();
    }
}
