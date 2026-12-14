package com.jstudy.inout.contract.entity;

import com.jstudy.inout.common.auth.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 계약서에 누가 언제 무엇을 했는지. 고칠 때는 이유와 바뀐 항목을 함께 남긴다. 지우거나 고치지 않는다 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "work_contract_log")
public class WorkContractLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "log_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contract_id", nullable = false)
    private WorkContract contract;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id", nullable = false)
    private User actor;

    @Column(name = "actor_name", nullable = false)
    private String actorName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "actor_role", nullable = false, length = 10)
    private ContractRole actorRole;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private ContractAction action;

    @Column(length = 200)
    private String reason;

    /** 바뀐 항목. 한 줄에 하나 */
    @Column(length = 70_000)
    private String changes;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public WorkContractLog(WorkContract contract, User actor, ContractRole role, ContractAction action, String reason, List<String> changes, LocalDateTime at) {
        this.contract = contract;
        this.actor = actor;
        this.actorName = actor.getName();
        this.actorRole = role;
        this.action = action;
        this.reason = reason;
        this.changes = changes.isEmpty() ? null : String.join("\n", changes);
        this.createdAt = at;
    }

    public List<String> changeLines() {
        return changes == null ? List.of() : List.of(changes.split("\n"));
    }
}
