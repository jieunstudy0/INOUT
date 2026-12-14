package com.jstudy.inout.notification.service;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.notification.dto.NotificationResponse;
import com.jstudy.inout.notification.entity.Notification;
import com.jstudy.inout.notification.entity.NotificationMenu;
import com.jstudy.inout.notification.repository.NotificationRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 내 알림 조회·읽음 처리. 항상 로그인한 사용자 본인의 알림만 다룬다. */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class NotificationService {

    /** 이 기간이 지난 알림은 지운다 */
    static final long RETENTION_DAYS = 90;
    private static final int MAX_PAGE_SIZE = 50;

    private final NotificationRepository notificationRepository;

    public Page<NotificationResponse> getMyNotifications(Long userId, int page, int size) {
        return getMyNotifications(userId, null, page, size);
    }

    /** linkPrefix가 있으면 링크가 그 주소로 시작하는 알림만 (같은 알림이 [알림] 목록과 업무 화면에 함께 보이고, 읽음도 함께 바뀐다). */
    public Page<NotificationResponse> getMyNotifications(Long userId, String linkPrefix, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        PageRequest pageable = PageRequest.of(Math.max(page, 0), safeSize);
        Page<Notification> found = (linkPrefix == null || linkPrefix.isBlank())
                ? notificationRepository.findByRecipientIdOrderByIdDesc(userId, pageable)
                : notificationRepository.findByRecipientIdAndLinkUrlStartingWithOrderByIdDesc(userId, linkPrefix, pageable);
        return found.map(NotificationResponse::from);
    }

    /** 탭 하나의 알림 */
    public Page<NotificationResponse> getMenuNotifications(Long userId, NotificationMenu menu, int page, int size) {
        Specification<Notification> inMenu = (root, query, cb) -> cb.and(
                cb.equal(root.get("recipientId"), userId),
                cb.or(menu.linkPrefixes().stream().map(p -> cb.like(root.get("linkUrl"), p + "%")).toArray(Predicate[]::new)));
        return notificationRepository.findAll(inMenu, PageRequest.of(Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_PAGE_SIZE), Sort.by(Sort.Direction.DESC, "id"))).map(NotificationResponse::from);
    }

    /** 탭마다 안 읽은 개수. 없는 탭은 0 */
    public Map<NotificationMenu, Long> getUnreadCountsByMenu(Long userId) {
        Map<NotificationMenu, Long> counts = new EnumMap<>(NotificationMenu.class);
        for (NotificationMenu menu : NotificationMenu.values()) {
            counts.put(menu, 0L);
        }
        for (Object[] row : notificationRepository.countUnreadByLink(userId)) {
            NotificationMenu menu = NotificationMenu.of((String) row[0]);
            if (menu != null) {
                counts.merge(menu, (Long) row[1], Long::sum);
            }
        }
        return counts;
    }

    public long getUnreadCount(Long userId) {
        return notificationRepository.countByRecipientIdAndReadFalse(userId);
    }

    @Transactional
    public void markRead(Long userId, Long notificationId) {
        Notification n = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new InoutException(ErrorCode.NOTIFICATION_NOT_FOUND));
        if (!n.getRecipientId().equals(userId)) {
            throw new InoutException(ErrorCode.NOT_OWNER, "본인의 알림만 읽음 처리할 수 있습니다.");
        }
        n.markRead();
    }

    @Transactional
    public int markAllRead(Long userId) {
        return notificationRepository.markAllRead(userId, LocalDateTime.now());
    }

    /** 탭 하나의 알림만 모두 읽음. 다른 탭의 안 읽은 알림은 그대로 둔다 */
    @Transactional
    public int markAllRead(Long userId, NotificationMenu menu) {
        List<String> links = notificationRepository.countUnreadByLink(userId).stream()
                .map(row -> (String) row[0]).filter(link -> NotificationMenu.of(link) == menu).toList();
        return links.isEmpty() ? 0 : notificationRepository.markReadByLinks(userId, links, LocalDateTime.now());
    }

    /** 매일 새벽 4시, 보관 기간이 지난 알림을 지운다. */
    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    @Transactional
    public void deleteExpired() {
        int deleted = notificationRepository.deleteOlderThan(LocalDateTime.now().minusDays(RETENTION_DAYS));
        if (deleted > 0) {
            log.info("[알림] 보관 기간({}일) 지난 알림 {}건 삭제", RETENTION_DAYS, deleted);
        }
    }
}
