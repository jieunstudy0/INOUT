import http from 'k6/http';

const BASE = __ENV.BASE_URL || 'http://frontend';
const JSON_HEADERS = { 'Content-Type': 'application/json' };

export function login(email) {
  const res = http.post(`${BASE}/api/user/login`, JSON.stringify({ email, password: __ENV.DEMO_PASSWORD }),
    { headers: JSON_HEADERS, tags: { name: 'login' } });
  if (res.status !== 200) throw new Error(`로그인 실패 ${email}: ${res.status}`);
  return res.json('body.accessToken');
}

export function call(method, path, token, body, name) {
  return http.request(method, `${BASE}${path}`, body ? JSON.stringify(body) : null,
    { headers: { ...JSON_HEADERS, Authorization: `Bearer ${token}` }, tags: { name: name || path } });
}

export const resultCode = (res) => { try { return res.json('header.resultCode'); } catch (e) { return `HTTP_${res.status}`; } };
