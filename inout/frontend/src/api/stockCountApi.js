import client, { unwrap } from './apiClient';

// ── 직원: 실사표 출력 · 사진 읽기 · 제출 ──────────────────────────────────────
export function getStockCountSheets() {
  return unwrap(client.get('/emp/stock-counts', { errorContext: '실사표 목록을 불러오지 못했습니다.' }));
}

/** full: true면 매장의 모든 상품(전체 실사), false면 확인이 필요한 상품만 */
export function createStockCountSheet(full) {
  return unwrap(client.post('/emp/stock-counts', null, { params: { full } }));
}

export function getStockCountSheet(sheetId) {
  return unwrap(client.get(`/emp/stock-counts/${sheetId}`, { errorContext: '실사표를 불러오지 못했습니다.' }));
}

/** 펜으로 적은 영수증 사진을 올리면 AI가 실재고를 읽어 채운 실사표를 돌려준다. */
export function scanStockCountPhoto(sheetId, file) {
  const formData = new FormData();
  formData.append('photo', file);
  return unwrap(
    client.post(`/emp/stock-counts/${sheetId}/scan`, formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 90_000,
    })
  );
}

/** 직접 입력해 제출한 뒤 손으로 적은 영수증 사진을 붙인다. AI는 제출한 숫자와 대조만 하고 값은 바꾸지 않는다. */
export function attachStockCountReceipt(sheetId, file) {
  const formData = new FormData();
  formData.append('photo', file);
  return unwrap(
    client.post(`/emp/stock-counts/${sheetId}/receipt`, formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 90_000,
    })
  );
}

/** lines: [{ lineId, countedQty(null이면 세지 않음) }] */
export function submitStockCount(sheetId, lines) {
  return unwrap(client.post(`/emp/stock-counts/${sheetId}/submit`, { lines }));
}

// ── 점주: 확인 · 승인 · 반려 (매장 재고 실사는 소속 매장 점주가 승인한다) ─────────────────────────────────────────────────
export function getOwnerStockCountSheets(status) {
  return unwrap(
    client.get('/owner/stock-counts', {
      errorContext: '실사표 목록을 불러오지 못했습니다.',
      params: { status: status || undefined },
    })
  );
}

export function getOwnerStockCountSheet(sheetId) {
  return unwrap(client.get(`/owner/stock-counts/${sheetId}`, { errorContext: '실사표를 불러오지 못했습니다.' }));
}

export function approveStockCount(sheetId) {
  return unwrap(client.post(`/owner/stock-counts/${sheetId}/approve`));
}

/** 직원이 첨부한 영수증을 AI가 확실히 읽은 값으로 한 줄을 정정한다 (반영 완료면 매장 재고도 차이만큼 고친다). */
export function correctStockCountToReceipt(sheetId, lineId) {
  return unwrap(client.post(`/owner/stock-counts/${sheetId}/lines/${lineId}/receipt-correction`));
}

export function rejectStockCount(sheetId, reason) {
  return unwrap(client.post(`/owner/stock-counts/${sheetId}/reject`, { reason }));
}
