// ③ 재고가 50개뿐인데 1개짜리 발주 100건을 본사 두 명이 같은 발주까지 겹쳐서 승인한다(요청 200건).
//    50건만 승인되고 50건은 자동 반려·환불되어야 하며, 한 발주가 두 번 처리되면 안 된다.
import { Counter } from 'k6/metrics';
import exec from 'k6/execution';
import { login, call, resultCode } from './common.js';

const ok = new Counter('approve_ok'), shortage = new Counter('approve_shortage'), done = new Counter('approve_already_done'), other = new Counter('approve_other');
export const options = {
  scenarios: { approve: { executor: 'shared-iterations', vus: 20, iterations: 200, maxDuration: '90s' } },
  thresholds: { approve_ok: ['count==50'], approve_shortage: ['count==50'], approve_already_done: ['count==100'] },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
};
const orders = __ENV.ORDERS.split(',').map((x) => { const [id, detail] = x.split(':'); return { id, key: `${detail}:1` }; });
export const setup = () => [login('admin1@test.com'), login('admin2@test.com')];

export default function (tokens) {
  const n = exec.scenario.iterationInTest;       // 0·1번이 같은 발주, 2·3번이 같은 발주 … 를 거의 동시에 승인한다
  const order = orders[Math.floor(n / 2)];
  const res = call('PATCH', `/api/admin/orders/${order.id}/approve`, tokens[n % 2], { quantityKey: order.key }, '/api/admin/orders/{id}/approve');
  const code = resultCode(res);
  if (res.status === 200) ok.add(1);
  else if (code === 'STOCK_SHORTAGE') shortage.add(1);
  else if (code === 'INVALID_ORDER_STATUS') done.add(1);
  else { other.add(1); console.error(`예상하지 못한 결과: ${res.status} ${code}`); }
}
