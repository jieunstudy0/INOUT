import client, { unwrap } from './apiClient';

/** 우리 매장으로 오는 배송 전체 (다른 직원이 올린 발주 포함). 항목마다 receiptPending이 온다. */
export function getEmpStoreDeliveryList({ status, page = 0, size = 10 } = {}) {
  const params = { page, size };
  if (status) params.status = status;
  return unwrap(client.get('/emp/deliveries/store', { errorContext: '배송 목록을 불러오지 못했습니다.', params }));
}

/** 우리 매장 배송 상세 (조회만). 다른 매장의 발주 번호면 거절된다. silent: 배송이 아직 없어도 오류를 띄우지 않는다 */
export function getEmpStoreDeliveryDetail(orderId, { silent = false } = {}) {
  return unwrap(client.get(`/emp/deliveries/store/${orderId}`, { errorContext: '배송 상세를 불러오지 못했습니다.', silent }));
}

export function getEmpDeliveryList({ status, page = 0, size = 10 } = {}) {
  const params = { page, size };
  if (status) params.status = status;
  return unwrap(client.get('/emp/deliveries', { errorContext: '배송 목록을 불러오지 못했습니다.', params }));
}
