import client, { unwrap } from './apiClient';

/**
 * 본사 공급 매출. 날짜(YYYY-MM-DD)를 비우면 이번 달 1일부터 오늘까지.
 * { from, to, money: { paid, refunded, net }, previous: { from, to, net }, months, stores, items }
 */
export function getSupplySales(params) {
  return unwrap(client.get('/admin/sales', { errorContext: '공급 매출을 불러오지 못했습니다.', params }));
}
