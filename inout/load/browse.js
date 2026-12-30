// ① 여러 사람이 동시에 화면을 여는 상황. 한 사람이 화면 하나를 열고 1초 쉰다.
import { check, sleep } from 'k6';
import { login, call } from './common.js';

const LEVELS = (__ENV.LEVELS || '10,30,60,100').split(',').map(Number);
const WARMUP = 15, HOLD = 20;

const scenarios = { warmup: { executor: 'constant-vus', vus: 10, duration: `${WARMUP}s`, gracefulStop: '2s', tags: { level: 'warmup' } } };
const thresholds = { checks: ['rate>0.99'] };
LEVELS.forEach((vus, i) => {
  scenarios[`users_${vus}`] = { executor: 'constant-vus', vus, duration: `${HOLD}s`, startTime: `${WARMUP + 3 + i * (HOLD + 3)}s`, gracefulStop: '2s', tags: { level: `${vus}` } };
  thresholds[`http_req_duration{level:${vus}}`] = ['p(95)<1000'];
  thresholds[`http_req_failed{level:${vus}}`] = ['rate<0.01'];
  thresholds[`http_reqs{level:${vus}}`] = ['count>0'];
});
export const options = { scenarios, thresholds, summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'] };

const SCREENS = {
  owner: [['/api/owner/dashboard/summary', '/api/notifications/unread-counts'], ['/api/owner/orders'], ['/api/owner/store-stocks'], ['/api/owner/deposit']],
  emp: [['/api/emp/dashboard/summary', '/api/notifications/unread-counts'], ['/api/emp/stocks'], ['/api/emp/store-stocks'], ['/api/emp/orders']],
  admin: [['/api/admin/dashboard/board', '/api/admin/dashboard/statistics'], ['/api/admin/orders/page'], ['/api/admin/stocks']],
};

export function setup() {
  const people = [];
  for (let i = 1; i <= 5; i++) people.push({ role: 'owner', token: login(`owner${i}@test.com`) });
  for (let i = 1; i <= 12; i++) people.push({ role: 'emp', token: login(`emp${i}@test.com`) });
  for (let i = 1; i <= 2; i++) people.push({ role: 'admin', token: login(`admin${i}@test.com`) });
  return people;
}

export default function (people) {
  const me = people[__VU % people.length];
  const screens = SCREENS[me.role];
  for (const path of screens[__ITER % screens.length]) {
    check(call('GET', path, me.token), { '200': (r) => r.status === 200 });
  }
  sleep(1);
}
