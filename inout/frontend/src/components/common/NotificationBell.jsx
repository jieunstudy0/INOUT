import { useEffect, useState } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import { getUnreadNotificationCount } from '../../api/notificationApi';

const POLL_MS = 60_000;

/*
 * 안 읽은 개수는 화면에 종이 몇 개 있든 한 곳에서만 서버에 묻는다.
 * 위쪽 메뉴(TopNav)는 넓은 화면용과 휴대폰용 종을 둘 다 만들어 두고 하나를 숨기므로,
 * 종마다 따로 물으면 같은 요청이 두 번씩 나갔다(화면을 옮길 때마다, 1분마다).
 */
let shared = 0;
const listeners = new Set();
let timer = null;
let inFlight = null;

function refreshShared() {
  if (inFlight) return inFlight;
  inFlight = getUnreadNotificationCount()
    .then((n) => {
      shared = Number(n) || 0;
      listeners.forEach((fn) => fn(shared));
    })
    .catch(() => {})
    .finally(() => { inFlight = null; });
  return inFlight;
}

function subscribe(fn) {
  listeners.add(fn);
  if (listeners.size === 1) {
    timer = setInterval(refreshShared, POLL_MS);
    window.addEventListener('focus', refreshShared);
    window.addEventListener('inout:notifications-changed', refreshShared);
  }
  return () => {
    listeners.delete(fn);
    if (listeners.size === 0) {
      clearInterval(timer);
      timer = null;
      window.removeEventListener('focus', refreshShared);
      window.removeEventListener('inout:notifications-changed', refreshShared);
    }
  };
}

/**
 * 헤더 알림 종. 안 읽은 개수를 1분마다, 그리고 화면을 옮길 때마다 다시 읽는다.
 * basePath: '/admin' | '/emp' | '/owner' — 누르면 {basePath}/notifications 로 이동한다.
 */
export default function NotificationBell({ basePath }) {
  const [count, setCount] = useState(shared);
  const navigate = useNavigate();
  const location = useLocation();

  useEffect(() => subscribe(setCount), []);

  // 화면을 옮길 때마다 다시 읽는다. 종이 둘이어도 같은 순간의 요청은 하나로 합쳐진다(inFlight).
  useEffect(() => { refreshShared(); }, [location.pathname]);

  return (
    <button type="button" onClick={() => navigate(`${basePath}/notifications`)}
      aria-label={count > 0 ? `안 읽은 알림 ${count}개` : '알림'}
      className="relative p-2 rounded-xl text-slate-500 hover:bg-slate-100 hover:text-slate-800">
      <svg className="w-5 h-5" fill="none" viewBox="0 0 24 24" strokeWidth="1.75" stroke="currentColor">
        <path strokeLinecap="round" strokeLinejoin="round" d="M14.857 17.082a23.848 23.848 0 005.454-1.31A8.967 8.967 0 0118 9.75v-.7V9A6 6 0 006 9v.75a8.967 8.967 0 01-2.312 6.022c1.733.64 3.56 1.085 5.455 1.31m5.714 0a24.255 24.255 0 01-5.714 0m5.714 0a3 3 0 11-5.714 0" />
      </svg>
      {count > 0 && (
        <span className="absolute -top-0.5 -right-0.5 min-w-[18px] h-[18px] px-1 rounded-full bg-rose-500 text-white text-[10px] font-bold flex items-center justify-center">
          {count > 99 ? '99+' : count}
        </span>
      )}
    </button>
  );
}
