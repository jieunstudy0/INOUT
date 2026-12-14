import client, { unwrap } from './apiClient';

/**
 * linkPrefix를 주면 그 화면으로 이어지는 알림만 받는다 (예: '/owner/deposit' → 예치금 업무 알림).
 * menu를 주면 그 탭의 알림만 받는다 (utils/notificationMenus.js).
 */
export function getNotifications(page = 0, size = 20, linkPrefix, menu) {
  return unwrap(client.get('/notifications', {
    errorContext: '알림을 불러오지 못했습니다.',
    params: { page, size, linkPrefix: linkPrefix || undefined, menu: menu || undefined },
  }));
}

/** 헤더 배지용. 실패해도 화면에 오류를 띄우지 않는다 (주기적으로 다시 부른다). */
export function getUnreadNotificationCount() {
  return unwrap(client.get('/notifications/unread-count', { silent: true }));
}

/** 탭마다 안 읽은 개수 { STOCK: 1, ORDER: 0, … }. 실패하면 숫자만 안 보인다 */
export function getUnreadNotificationCounts() {
  return unwrap(client.get('/notifications/unread-counts', { silent: true }));
}

export function markNotificationRead(notificationId) {
  return unwrap(client.patch(`/notifications/${notificationId}/read`));
}

/** menu를 주면 그 탭만, 안 주면 모두 */
export function markAllNotificationsRead(menu) {
  return unwrap(client.patch('/notifications/read-all', null, { params: { menu: menu || undefined } }));
}
