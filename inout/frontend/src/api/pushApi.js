import client, { unwrap } from './apiClient';

/** 서버의 공개 키. 휴대폰 알림을 쓰지 않는 서버면 null */
export function getPushKey() {
  return unwrap(client.get('/push/config', { silent: true })).then((data) => data?.publicKey || null);
}

/** silent: 화면을 열 때 뒤에서 하는 등록은 실패해도 오류를 띄우지 않는다 */
export function registerPushDevice(subscription, { silent = false } = {}) {
  const { endpoint, keys } = subscription.toJSON();
  return unwrap(client.post('/push/subscriptions', { endpoint, p256dh: keys.p256dh, auth: keys.auth }, { silent }));
}

export function removePushDevice(endpoint, { silent = false } = {}) {
  return unwrap(client.delete('/push/subscriptions', { data: { endpoint }, silent }));
}
