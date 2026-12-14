import client, { unwrap } from './apiClient';

/**
 * 본사 공급 매출. 날짜(YYYY-MM-DD)를 비우면 이번 달 1일부터 오늘까지.
 * { from, to, money: { paid, refunded, net }, previous: { from, to, net }, months, stores, items }
 */
export function getSupplySales(params) {
  return unwrap(client.get('/admin/sales', { errorContext: '공급 매출을 불러오지 못했습니다.', params }));
}

/** 상품별 원가: [{ itemId, itemName, unit, categoryName, unitPrice, currentStock, stockCost, suppliers: [{ vendorId, name, factory, unitCost }] }] */
export function getItemCosts() {
  return unwrap(client.get('/admin/item-costs', { errorContext: '상품 원가를 불러오지 못했습니다.' }));
}

/** 바꾼 값만 보낸다. body: { stockCost(지금 재고의 원가, 그대로면 null), costs: [{ vendorId, unitCost(지우면 null) }] } → 저장한 뒤의 상품 한 줄 */
export function saveItemCost(itemId, body) {
  return unwrap(client.put(`/admin/item-costs/${itemId}`, body));
}
