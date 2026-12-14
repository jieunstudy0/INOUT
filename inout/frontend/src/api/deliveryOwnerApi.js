import client, { unwrap } from './apiClient';

export function getOwnerDeliveryList({ status, page = 0, size = 10 } = {}) {
  return unwrap(client.get('/owner/deliveries', {
    errorContext: '배송 목록을 불러오지 못했습니다.',
    params: { status, page, size },
  }));
}

/** 우리 매장 배송 상세 (조회만). 다른 매장의 발주 번호면 거절된다. silent: 배송이 아직 없어도 오류를 띄우지 않는다 */
export function getOwnerDeliveryDetail(orderId, { silent = false } = {}) {
  return unwrap(client.get(`/owner/deliveries/${orderId}`, { errorContext: '배송 상세를 불러오지 못했습니다.', silent }));
}
