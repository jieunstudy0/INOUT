import client, { unwrap } from './apiClient';


function getList(status) {
  const params = status ? { status } : {};
  return unwrap(client.get('/admin/orders', { errorContext: '발주 목록을 불러오지 못했습니다.', params }));
}


export function getListByStatuses(statuses) {
  if (!Array.isArray(statuses) || statuses.length === 0) return getList(null);
  if (statuses.length === 1) return getList(statuses[0]);
  return Promise.all(statuses.map((s) => getList(s))).then((results) => {
    const merged = results.reduce((acc, r) => acc.concat(Array.isArray(r) ? r : []), []);
    merged.sort((a, b) => new Date(b.requestDate) - new Date(a.requestDate));
    return merged;
  });
}

export function getDetail(orderId) {
  return unwrap(client.get(`/admin/orders/${orderId}`, { errorContext: '발주 상세를 불러오지 못했습니다.' }));
}


export function bulkApprove(orderIds) {
  return unwrap(client.post('/admin/orders/bulk-approve', { orderIds }));
}


export function processItems(orderId, items) {
  return unwrap(client.patch(`/admin/orders/${orderId}/process`, { items }));
}

export function approveOrder(orderId) {
  return unwrap(client.patch(`/admin/orders/${orderId}/approve`));
}

export function rejectOrder(orderId, body = {}) {
  return unwrap(client.patch(`/admin/orders/${orderId}/reject`, body));
}

/**
 * AI 제안 품목 승인/반려.
 * OrderAdmDetailPage는 { orderDetailId, approve, approvedQuantity } 형태를 넘기므로
 * 백엔드 process API의 { orderDetailId, status }로 변환합니다.
 */
export function approveAiSuggestedItems(orderId, items) {
  const payload = (items || []).map((item) => ({
    orderDetailId: item.orderDetailId,
    status: item.approve === false ? 'REJECTED' : (item.status || 'APPROVED'),
  }));
  return processItems(orderId, payload);
}

/**
 * 본사 구매 발주 입고(검수) — items: [{ orderDetailId, receivedQuantity(이번에 받은 수량) }]
 * closeRemaining: true면 덜 받은 수량은 더 기다리지 않고 이번 입고로 닫는다. false면 남은 수량을 기다린다(나중에 또 입고).
 */
export function receiveHqInbound(orderId, items, closeRemaining = false) {
  return unwrap(client.post(`/admin/orders/${orderId}/inbound`, { items, closeRemaining }));
}

/** 생산 요청 — 생산 시작 (생산 대기 → 생산 중) */
export function startProduction(orderId) {
  return unwrap(client.post(`/admin/orders/${orderId}/production/start`));
}

/** 생산 요청 — 공장 출고. items: [{ orderDetailId, lotNo(필수), expiryDate }]. 본사로 오는 배송이 시작된다 */
export function shipProduction(orderId, items) {
  return unwrap(client.post(`/admin/orders/${orderId}/production/ship`, { items }));
}

/** 생산 요청 — 생산 불가 (생산 대기·생산 중일 때만) */
export function cancelProduction(orderId, reason) {
  return unwrap(client.post(`/admin/orders/${orderId}/production/cancel`, { reason }));
}

/** 입고 요청 작성용 상품 목록 — 협력사·창고 재고·이미 주문 중인 수량 */
export function getHqPurchaseItems() {
  return unwrap(client.get('/admin/orders/hq-purchase/items', { errorContext: '상품 목록을 불러오지 못했습니다.' }));
}

/** 입고 요청 직접 작성 — { items: [{ itemId, vendorId(null=주 협력사), quantity }], memo } → { orderIds } (협력사별로 나뉨) */
export function createHqPurchase(body) {
  return unwrap(client.post('/admin/orders/hq-purchase', body));
}
