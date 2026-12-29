import client, { unwrap } from './apiClient';

/** keyword: 주문번호(# 있어도 됨)·수령인·운송장 번호·연락처 */
export function getDeliveryList({ status, keyword, page = 0, size = 10 } = {}) {
  const params = { page, size };
  if (status) params.status = status;
  if (keyword && keyword.trim()) params.keyword = keyword.trim();
  return unwrap(client.get('/admin/deliveries', { errorContext: '배송 목록을 불러오지 못했습니다.', params }));
}

/**
 * 본사 [수령 확인]: 매장이 수령 확인한 배송과 품목별 발주·수령 수량.
 * orderId: 그 발주 한 건만, storeId: 그 지점만(0 = 지점이 없어진 직원의 발주), shortOnly: 덜 받은 것만
 */
export function getStoreReceipts({ orderId, storeId, shortOnly = false, page = 0, size = 10 } = {}) {
  const params = { page, size, shortOnly };
  if (orderId) params.orderId = orderId;
  if (storeId != null) params.storeId = storeId;
  return unwrap(client.get('/admin/deliveries/receipts', { errorContext: '수령 확인 내역을 불러오지 못했습니다.', params }));
}

/** 지점별 수령 확인 요약 (확인할 것이 많은 지점 먼저) */
export function getReceiptStores() {
  return unwrap(client.get('/admin/deliveries/receipts/stores', { errorContext: '지점별 수령 확인을 불러오지 못했습니다.' }));
}

/**
 * 부족분 보충 발송: items = [{ orderDetailId, quantity }] (0이면 그 품목은 보내지 않음).
 * 본사 재고에서 빠지고 매장 [수령 확인]에 보충분으로 다시 뜬다.
 */
export function resendShortage(orderId, items) {
  return unwrap(client.post(`/admin/deliveries/orders/${orderId}/resend`, { items }));
}

/** 본사 배송 상세: 보내는 품목, 시작된 발주, 진행 기록 */
export function getDeliveryDetail(orderId) {
  return unwrap(client.get(`/admin/deliveries/orders/${orderId}/detail`, { errorContext: '배송 상세를 불러오지 못했습니다.' }));
}

/** silent: 배송이 아직 없을 수 있는 화면에서 부를 때 오류 알림을 띄우지 않는다 */
export function getDeliveryByOrder(orderId, { silent = false } = {}) {
  return unwrap(client.get(`/admin/deliveries/orders/${orderId}`, { errorContext: '배송 정보를 불러오지 못했습니다.', silent }));
}

/** 택배사 연동 Mock 운송장 발급 (약 1초 지연) */
export function generateWaybill(deliveryId) {
  return unwrap(client.post(`/admin/deliveries/${deliveryId}/generate-waybill`));
}

/** expectedDate: 도착 예정일 'YYYY-MM-DD' */
export function startShipping(orderId, trackingNumber, expectedDate) {
  return unwrap(client.patch(`/admin/deliveries/orders/${orderId}/start`, { trackingNumber, expectedDate }));
}

export function changeExpectedDate(orderId, expectedDate) {
  return unwrap(client.patch(`/admin/deliveries/orders/${orderId}/expected-date`, { expectedDate }));
}

export function completeDelivery(orderId) {
  return unwrap(client.patch(`/admin/deliveries/orders/${orderId}/complete`));
}

/** 배송 조회 프록시 (실패 시 서버 Mock Fallback) */
export function trackDelivery({ carrier, trackingNumber }) {
  return unwrap(client.get('/deliveries/tracking', {
    errorContext: '배송 상태를 불러오지 못했습니다.',
    params: { carrier: carrier || 'CJ대한통운', trackingNumber },
  }));
}
