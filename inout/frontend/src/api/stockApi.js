import client, { unwrap } from './apiClient';

export function getList(params) {
  return unwrap(client.get('/admin/stocks', { errorContext: '재고 목록을 불러오지 못했습니다.', params }));
}

export function getHistory(itemId, page = 0, size = 20) {
  return unwrap(
    client.get(`/admin/stocks/${itemId}/history`, { errorContext: '재고 이력을 불러오지 못했습니다.', params: { page, size } })
  );
}

export function getLowStockAlerts() {
  return unwrap(client.get('/admin/stocks/alerts/low-stock', { errorContext: '저재고 알림을 불러오지 못했습니다.' }));
}

export function adjustStock(itemId, adjustedQuantity, reason) {
  return unwrap(client.patch(`/admin/stocks/${itemId}/adjust`, { adjustedQuantity, reason }));
}

export function registerStock(data) {
  return unwrap(client.post('/admin/stocks', data));
}



/** 상품 상세 (편집 화면). page·size는 이력 페이지 */
export function getStockDetail(itemId, page = 0, size = 20) {
  return unwrap(client.get(`/admin/stocks/${itemId}`, { errorContext: '상품 정보를 불러오지 못했습니다.', params: { page, size } }));
}

export function updateStock(itemId, data) {
  return unwrap(client.put(`/admin/stocks/${itemId}`, data));
}

export function deactivateStock(itemId) {
  return unwrap(client.delete(`/admin/stocks/${itemId}`));
}

export function receiveStock(itemId, quantity, memo) {
  return unwrap(client.post('/admin/stocks/receive', { itemId, quantity, memo }));
}

/** 협력사 목록 — 상품을 사 오는 곳과 입고까지 걸리는 날 */
export function getVendors() {
  return unwrap(client.get('/admin/vendors', { errorContext: '협력사 목록을 불러오지 못했습니다.' }));
}

// ── 자체 공장 ([상품·재고 › 공장]) ──
/** 모든 공장의 { factories, requests(할 일, 예정일 순), items(생산 상품) } */
export function getFactoryOverview() {
  return unwrap(client.get('/admin/factories', { errorContext: '공장 정보를 불러오지 못했습니다.' }));
}

/** { name, phone, leadTimeDays } */
export function updateFactory(factoryId, body) {
  return unwrap(client.put(`/admin/factories/${factoryId}`, body));
}

/** 생산 중단 — { reason, resumeDate(선택) } */
export function pauseFactory(factoryId, body) {
  return unwrap(client.post(`/admin/factories/${factoryId}/pause`, body));
}

export function resumeFactory(factoryId) {
  return unwrap(client.post(`/admin/factories/${factoryId}/resume`));
}

/** 이 공장에 아직 연결되지 않은 상품 (다른 공장에 연결됐으면 factoryName) */
export function getFactoryCandidates(factoryId) {
  return unwrap(client.get(`/admin/factories/${factoryId}/candidates`, { errorContext: '상품 목록을 불러오지 못했습니다.' }));
}

/** allowMove: 다른 공장의 상품을 옮긴다고 확인받았을 때만 true */
export function connectFactoryItems(factoryId, itemIds, allowMove) {
  return unwrap(client.post(`/admin/factories/${factoryId}/items`, { itemIds, allowMove }));
}

export function disconnectFactoryItems(factoryId, itemIds) {
  return unwrap(client.post(`/admin/factories/${factoryId}/items/disconnect`, { itemIds }));
}

/** 협력사·자체 공장 등록 — { name, phone, leadTimeDays, type: 'SUPPLIER' | 'FACTORY' } */
export function createVendor(body) {
  return unwrap(client.post('/admin/vendors', body));
}

export function getCategories() {
  return unwrap(client.get('/admin/stocks/categories', { errorContext: '카테고리를 불러오지 못했습니다.' }));
}

/** 본사 사진 업로드 → 저장 경로(/uploads/...) */
export function uploadAdminImage(file) {
  const formData = new FormData();
  formData.append('file', file);
  return unwrap(client.post('/admin/images/upload', formData, { headers: { 'Content-Type': 'multipart/form-data' } }));
}
