import client, { unwrap } from './apiClient';


export function getDashboardSummary() {
  return unwrap(client.get('/dashboard/summary', { errorContext: '대시보드를 불러오지 못했습니다.' }));
}

/** 본사: 종류별로 가장 오래 기다린 건 { oldestOrder, oldestDelivery, oldestIssue }와 기한이 가깝거나 지난 발주 { dueOrders, dueOrderCount } */
export function getAdminBoard() {
  return unwrap(client.get('/admin/dashboard/board', { errorContext: '먼저 볼 일을 불러오지 못했습니다.' }));
}

/** 본사 그래프: { monthlyTrends: [{ month, totalAmount }], storeFrequencies: [{ storeName, orderCount }], topConsumedItems: [{ itemName, unit, totalConsumed }] } */
export function getAdminStatistics() {
  return unwrap(client.get('/admin/dashboard/statistics', { errorContext: '발주 통계를 불러오지 못했습니다.' }));
}
