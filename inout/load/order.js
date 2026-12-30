// ② 예치금이 100건어치만 있을 때 한 매장이 200건을 동시에 발주한다. 정확히 100건만 결제되어야 한다.
import { Counter } from 'k6/metrics';
import { login, call, resultCode } from './common.js';

const ok = new Counter('order_ok'), noMoney = new Counter('order_insufficient'), other = new Counter('order_other');
export const options = {
  scenarios: { order: { executor: 'shared-iterations', vus: 30, iterations: 200, maxDuration: '60s' } },
  thresholds: { order_ok: ['count==100'], order_insufficient: ['count==100'] },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
};
export const setup = () => login('owner1@test.com');

export default function (token) {
  const res = call('POST', '/api/owner/orders', token, { items: [{ itemId: Number(__ENV.ITEM_ID), quantity: 1 }], memo: 'load' });
  const code = resultCode(res);
  if (res.status === 200) ok.add(1);
  else if (code === 'INSUFFICIENT_BALANCE') noMoney.add(1);
  else { other.add(1); console.error(`예상하지 못한 결과: ${res.status} ${code}`); }
}
