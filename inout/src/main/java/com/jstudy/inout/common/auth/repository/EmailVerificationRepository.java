package com.jstudy.inout.common.auth.repository;

import com.jstudy.inout.common.auth.entity.EmailVerification;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, Long> {

    /** 잠그고 읽는다: 번호를 동시에 여러 개 넣어 봐도 틀린 횟수가 빠짐없이 세어진다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM EmailVerification v WHERE v.email = :email")
    Optional<EmailVerification> findByEmailForUpdate(@Param("email") String email);

    @Modifying
    @Query("DELETE FROM EmailVerification v WHERE v.sentAt < :before")
    int deleteSentBefore(@Param("before") LocalDateTime before);
}
