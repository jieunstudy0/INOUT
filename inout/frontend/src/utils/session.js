import axios from 'axios';

/**
 * 로그인 정보 보관과 로그인 이어 가기.
 *
 * accessToken(1시간)은 API 요청마다 붙이고, 만료되면 refreshToken(로그인한 때부터 7일)으로 새로 받는다.
 * refreshToken을 두는 곳은 로그인 방법에 따라 다르다.
 *  - "자동 로그인"을 켠 로그인: localStorage — 브라우저를 닫았다 열어도 이어진다
 *  - 끈 로그인: sessionStorage — 탭을 열어 둔 동안만 이어진다
 *  - 구글 로그인: 서버가 HttpOnly 쿠키로 준다 (화면 코드는 읽을 수 없어 표시만 해 둔다)
 */
const ACCESS = 'accessToken';
const REFRESH = 'refreshToken';
const COOKIE_LOGIN = 'refreshInCookie';
const OTHER_TAB_WAIT_MS = 4000;

export function saveLogin({ accessToken, refreshToken, keep }) {
  clearSession();
  localStorage.setItem(ACCESS, accessToken);
  if (refreshToken) (keep ? localStorage : sessionStorage).setItem(REFRESH, refreshToken);
}

export function saveSocialLogin(accessToken) {
  clearSession();
  localStorage.setItem(ACCESS, accessToken);
  localStorage.setItem(COOKIE_LOGIN, '1');
}

export function clearSession() {
  localStorage.removeItem(ACCESS);
  localStorage.removeItem(REFRESH);
  localStorage.removeItem(COOKIE_LOGIN);
  sessionStorage.removeItem(REFRESH);
}

/**
 * 401을 받은 요청이 다시 보낼 때 쓸 토큰. 로그인을 이어 갈 수 없으면 null.
 * 서버에 연결할 수 없으면 예외를 던진다 (로그인이 끝난 것이 아니므로 로그아웃시키지 않는다).
 */
export function renewAccessToken(sentToken) {
  const current = localStorage.getItem(ACCESS);
  if (current && current !== sentToken) return Promise.resolve(current); // 그사이 다른 요청이나 다른 탭이 새로 받았다
  return refreshOnce();
}

/** 여러 요청이 한꺼번에 401을 받아도 갱신은 한 번만 한다 */
let refreshing = null;
function refreshOnce() {
  refreshing ??= refresh().finally(() => { refreshing = null; });
  return refreshing;
}

function ownRefreshToken() {
  const inTab = sessionStorage.getItem(REFRESH);
  const access = localStorage.getItem(ACCESS);
  // 다른 탭에서 다른 사람으로 로그인했으면 이 탭에 남은 예전 사람의 토큰은 쓰지 않는다
  const usable = inTab && (!access || subject(inTab) === subject(access)) ? inTab : null;
  return localStorage.getItem(REFRESH) || usable;
}
const canRefresh = () => !!ownRefreshToken() || !!localStorage.getItem(COOKIE_LOGIN);

async function refresh() {
  if (!canRefresh()) return askOtherTab();
  const before = localStorage.getItem(ACCESS);
  const refreshToken = ownRefreshToken();
  let token;
  try {
    const res = await axios.post('/api/user/refresh', refreshToken ? { refreshToken } : {}, { withCredentials: true, timeout: 15000 });
    token = res.data?.body?.accessToken;
  } catch (err) {
    const status = err?.response?.status;
    if (status >= 400 && status < 500) return null;
    throw err;
  }
  // 기다리는 사이 로그아웃했거나 다른 사람으로 로그인했으면 그쪽을 건드리지 않는다
  if (!token || !canRefresh() || ownRefreshToken() !== refreshToken) return null;
  if (before && subject(before) !== subject(token)) return null;
  localStorage.setItem(ACCESS, token);
  return token;
}

function subject(token) {
  try {
    return JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).sub;
  } catch {
    return null;
  }
}

/**
 * "자동 로그인"을 끄면 refreshToken이 로그인한 탭에만 있다. 새 탭으로 연 화면은 그 탭에 갱신을 부탁한다.
 */
const channel = typeof BroadcastChannel === 'undefined' ? null : new BroadcastChannel('inout-session');

channel?.addEventListener('message', async ({ data }) => {
  if (data?.type !== 'need-token' || !canRefresh()) return;
  const token = await renewAccessToken(data.sentToken).catch(() => null);
  if (token) channel.postMessage({ type: 'token', token });
});

function askOtherTab() {
  if (!channel) return Promise.resolve(null);
  return new Promise((resolve) => {
    const finish = (token) => {
      clearTimeout(timer);
      channel.removeEventListener('message', onMessage);
      resolve(token);
    };
    const onMessage = ({ data }) => { if (data?.type === 'token') finish(data.token); };
    const timer = setTimeout(() => finish(null), OTHER_TAB_WAIT_MS);
    channel.addEventListener('message', onMessage);
    channel.postMessage({ type: 'need-token', sentToken: localStorage.getItem(ACCESS) });
  });
}
