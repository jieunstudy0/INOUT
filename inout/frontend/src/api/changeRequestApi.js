import client, { unwrap } from './apiClient';

/**
 * 수정 요청 남기기. request는 JSON 조각으로, photo는 선택 파일로 함께 보낸다.
 * request: { category, issueType, refType, refId, title, content, items: [{ orderDetailId, quantity }], wrongItems: [{ itemId, quantity }] }
 */
export function createChangeRequest(request, photo) {
  const formData = new FormData();
  formData.append('request', new Blob([JSON.stringify(request)], { type: 'application/json' }));
  if (photo) formData.append('photo', photo);
  return unwrap(client.post('/change-requests', formData, { headers: { 'Content-Type': 'multipart/form-data' } }));
}

/**
 * 매장이 보낸 요청: 같은 매장 직원·점주가 함께 본다. step: REQUEST_STEPS의 key (비우면 전부)
 * view: TO_OWNER 점주에게 / TO_HQ 본사로 / TO_HQ_BY_EMPLOYEE 직원이 본사로 / TO_HQ_BY_OWNER 점주가 본사로 / DEPOSIT 예치금 충전 요청 (비우면 수정 요청 전부)
 */
export function getStoreChangeRequests({ view, step, mineOnly } = {}, page = 0) {
  return unwrap(client.get('/change-requests/store', {
    errorContext: '매장의 요청을 불러오지 못했습니다.',
    params: { page, view: view || undefined, step: step || undefined, mineOnly: mineOnly || undefined },
  }));
}

/** 매장이 보낸 요청의 단계별 건수 { REQUESTED, RECEIVED, COUNTED, FINISHED } */
export function getStoreChangeRequestCounts({ view, mineOnly } = {}) {
  return unwrap(client.get('/change-requests/store/counts', { params: { view: view || undefined, mineOnly: mineOnly || undefined } }));
}

/**
 * 받은 요청함. filter: { openOnly } 처리 안 된 것만, { category } 그 종류만, { excludeCategory } 그 종류를 빼고,
 * 본사만: { orderId } 그 발주, { storeId } 그 매장, { issueType } 배송 이상의 세부 종류
 */
export function getChangeRequestInbox(filter = {}, page = 0) {
  return unwrap(client.get('/change-requests/inbox', {
    errorContext: '받은 요청을 불러오지 못했습니다.',
    params: {
      page,
      openOnly: filter.openOnly || undefined,
      category: filter.category || undefined,
      excludeCategory: filter.excludeCategory || undefined,
      orderId: filter.orderId || undefined,
      storeId: filter.storeId || undefined,
      issueType: filter.issueType || undefined,
    },
  }));
}

/** 본사: 매장·종류별 건수 [{ storeId, storeName, category, issueType, total, open }] */
export function getChangeRequestCounts() {
  return unwrap(client.get('/change-requests/inbox/counts'));
}

/** 요청 상세: { request, order, stockIssue, confirmed, logs } */
export function getChangeRequest(requestId) {
  return unwrap(client.get(`/change-requests/${requestId}`, { errorContext: '요청을 불러오지 못했습니다.' }));
}

/** 오배송 신고에서 고를 본사 상품: [{ itemId, name, unitDescription }] */
export function getIssueItemOptions() {
  return unwrap(client.get('/change-requests/items', { errorContext: '상품 목록을 불러오지 못했습니다.' }));
}

/** 매장: 잘못 온 상품을 본사로 보냈다고 알리기 */
export function sendReturn(requestId, note) {
  return unwrap(client.post(`/change-requests/${requestId}/return/send`, { note }));
}

/** 본사: 잘못 간 상품 정리. lines: [{ itemId, restockQuantity }] */
export function receiveReturn(requestId, lines) {
  return unwrap(client.post(`/change-requests/${requestId}/return/receive`, { lines }));
}

/**
 * 본사: 덜 갔거나 파손되거나 잘못 간 수량 확인 → 재고 반영.
 * lines: [{ orderDetailId, quantity, storeStock, backToHq }], wrongItems: [{ itemId, quantity }] (오배송만)
 */
export function confirmChangeRequest(requestId, lines, wrongItems = []) {
  return unwrap(client.post(`/change-requests/${requestId}/confirm`, { lines, wrongItems }));
}

/** 요청을 보낼 때 고를 대상 (매장 재고 정정·발주 수정·연차 변경): [{ id, name, detail }] */
export function getRequestTargets(category) {
  return unwrap(client.get('/change-requests/targets', { params: { category }, errorContext: '고를 대상을 불러오지 못했습니다.' }));
}

/** 점주: 고칠 대상의 지금 값 { targetType, options, stock | order | leave | profile }. targetId는 대상 없이 온 요청에서 고른 것 */
export function getRequestTask(requestId, targetId) {
  return unwrap(client.get(`/change-requests/${requestId}/task`, { params: { targetId: targetId || undefined }, errorContext: '고칠 대상을 불러오지 못했습니다.' }));
}

/** 점주: 고치고 요청 완료. kind: 'stock' | 'order' | 'leave' | 'profile' (body는 서버 OwnerResolveDtos) */
export function resolveRequest(requestId, kind, body) {
  return unwrap(client.post(`/change-requests/${requestId}/resolve/${kind}`, body));
}

/** 점주: 발주나 연차를 취소하고 요청 완료. kind: 'order' | 'leave' */
export function cancelRequestTarget(requestId, kind, body) {
  return unwrap(client.post(`/change-requests/${requestId}/resolve/${kind}/cancel`, body));
}

/** 본사: 부족분 다시 보내기. items: [{ orderDetailId, quantity }] */
export function resendChangeRequest(requestId, items) {
  return unwrap(client.post(`/change-requests/${requestId}/resend`, { items }));
}

/** 본사: 부족분 예치금 환불. items: [{ orderDetailId, quantity }] */
export function refundChangeRequest(requestId, items) {
  return unwrap(client.post(`/change-requests/${requestId}/refund`, { items }));
}

/** 보낸 요청 취소 — 받는 쪽이 처리를 시작하기 전('접수')에만 된다. */
export function cancelChangeRequest(requestId) {
  return unwrap(client.post(`/change-requests/${requestId}/cancel`));
}

export function changeRequestStatus(requestId, status, message) {
  return unwrap(client.patch(`/change-requests/${requestId}/status`, { status, message }));
}

/** 본사: 수령 확인이 빠진 신고에서 매장에 수령 확인을 해 달라고 알린다 (하루에 한 번) */
export function askReceipt(requestId) {
  return unwrap(client.post(`/change-requests/${requestId}/receipt/ask`));
}

/** 본사: 매장 대신 받은 수량을 적는다. lines: [{ orderDetailId, quantity }] 모든 품목 */
export function receiveForStore(requestId, lines) {
  return unwrap(client.post(`/change-requests/${requestId}/receipt`, { lines }));
}

export function getMyChangeRequests(page = 0) {
  return unwrap(client.get('/change-requests/mine', { errorContext: '보낸 요청을 불러오지 못했습니다.', params: { page } }));
}
