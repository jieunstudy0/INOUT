package com.jstudy.inout.notification.push;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {

    /** 등록하거나, 이미 있는 기기면 주인과 키를 바꾼다. 두 탭이 동시에 등록해도 한 문장이라 중복 오류가 나지 않는다 */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, created_at)
            VALUES (:userId, :endpoint, :p256dh, :auth, NOW(6))
            ON DUPLICATE KEY UPDATE user_id = :userId, p256dh = :p256dh, auth = :auth
            """)
    void register(@Param("userId") Long userId, @Param("endpoint") String endpoint,
                  @Param("p256dh") String p256dh, @Param("auth") String auth);

    /** 휴직·퇴사한 사람의 기기는 뺀다 */
    @Query("""
            SELECT s FROM PushSubscription s
            WHERE s.userId IN :userIds
              AND EXISTS (SELECT u.id FROM User u
                          WHERE u.id = s.userId AND u.status = com.jstudy.inout.common.auth.entity.UserStatus.ACTIVE)
            """)
    List<PushSubscription> findAllOfActiveUsers(@Param("userIds") Collection<Long> userIds);

    @Transactional
    @Modifying
    @Query("DELETE FROM PushSubscription s WHERE s.endpoint = :endpoint AND s.userId = :userId")
    int deleteMine(@Param("userId") Long userId, @Param("endpoint") String endpoint);
}
