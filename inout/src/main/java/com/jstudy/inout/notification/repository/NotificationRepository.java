package com.jstudy.inout.notification.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.jstudy.inout.notification.entity.Notification;

public interface NotificationRepository extends JpaRepository<Notification, Long>, JpaSpecificationExecutor<Notification> {

    Page<Notification> findByRecipientIdOrderByIdDesc(Long recipientId, Pageable pageable);

    /** 한 업무 화면(예: 예치금 → 직원 충전 요청)에 그 업무 알림만 보여 줄 때 쓴다. 링크 주소 앞부분으로 고른다. */
    Page<Notification> findByRecipientIdAndLinkUrlStartingWithOrderByIdDesc(Long recipientId, String linkPrefix, Pageable pageable);

    long countByRecipientIdAndReadFalse(Long recipientId);

    /** 안 읽은 알림의 링크와 개수 [linkUrl, count]. 어느 탭인지는 NotificationMenu가 정한다 */
    @Query("SELECT n.linkUrl, COUNT(n) FROM Notification n WHERE n.recipientId = :recipientId AND n.read = false GROUP BY n.linkUrl")
    List<Object[]> countUnreadByLink(@Param("recipientId") Long recipientId);

    @Modifying
    @Query("UPDATE Notification n SET n.read = true, n.readAt = :now WHERE n.recipientId = :recipientId AND n.read = false AND n.linkUrl IN :links")
    int markReadByLinks(@Param("recipientId") Long recipientId, @Param("links") Collection<String> links, @Param("now") LocalDateTime now);

    List<Notification> findAllByRecipientId(Long recipientId);

    @Modifying
    @Query("UPDATE Notification n SET n.read = true, n.readAt = :now WHERE n.recipientId = :recipientId AND n.read = false")
    int markAllRead(@Param("recipientId") Long recipientId, @Param("now") LocalDateTime now);

    @Modifying
    @Query("DELETE FROM Notification n WHERE n.createdAt < :before")
    int deleteOlderThan(@Param("before") LocalDateTime before);
}
