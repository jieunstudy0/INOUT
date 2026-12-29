import { useState, useEffect, useCallback } from 'react';
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import {
  getNotifications, getUnreadNotificationCount, getUnreadNotificationCounts, markNotificationRead, markAllNotificationsRead,
} from '../api/notificationApi';
import PushToggle from '../components/common/PushToggle';
import PillTabs from '../components/common/PillTabs';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import { notificationMenus } from '../utils/notificationMenus';

const PAGE_SIZE = 20;

function timeAgo(value) {
  if (!value) return '';
  const diff = (Date.now() - new Date(value).getTime()) / 1000;
  if (diff < 60) return '방금';
  if (diff < 3600) return `${Math.floor(diff / 60)}분 전`;
  if (diff < 86400) return `${Math.floor(diff / 3600)}시간 전`;
  if (diff < 86400 * 7) return `${Math.floor(diff / 86400)}일 전`;
  return new Date(value).toLocaleDateString('ko-KR');
}

const notifyBell = () => window.dispatchEvent(new Event('inout:notifications-changed'));

/**
 * 내 알림 (모든 역할 공용). 메뉴별 탭으로 나눠 보고, 누르면 읽음 처리하고 관련 화면으로 이동한다.
 * 고른 탭은 주소(?menu=)에 남아, 알림을 보고 뒤로 와도 그 탭이 열린다.
 */
export default function NotificationsPage() {
  const { pathname } = useLocation();
  const [params, setParams] = useSearchParams();
  const menus = notificationMenus(pathname);
  const menu = menus.find((m) => m.key === params.get('menu'))?.key || '';
  const [unread, setUnread] = useState({ total: 0, menus: {} });
  const [version, setVersion] = useState(0);

  useEffect(() => {
    Promise.all([getUnreadNotificationCount(), getUnreadNotificationCounts()])
      .then(([total, byMenu]) => setUnread({ total: Number(total) || 0, menus: byMenu || {} }))
      .catch(() => { /* 숫자만 안 보인다 */ });
  }, [menu, version]);

  const tabs = [{ key: '', label: '전체', count: unread.total }, ...menus.map((m) => ({ ...m, count: unread.menus[m.key] }))];
  const current = tabs.find((t) => t.key === menu);

  const readAll = async () => {
    try {
      await markAllNotificationsRead(menu);
      setVersion((v) => v + 1);
      notifyBell();
    } catch {
      /* interceptor */
    }
  };

  return (
    <div className="space-y-4 max-w-2xl mx-auto">
      <div className="flex items-end justify-between gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">알림</h2>
          <p className="text-sm text-slate-500 mt-0.5 break-keep">최근 90일 알림을 보여 줍니다. 탭의 숫자는 안 읽은 알림입니다.</p>
        </div>
        {current.count > 0 && (
          <button type="button" onClick={readAll}
            className="px-3 py-2 text-xs font-semibold rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 whitespace-nowrap">
            {menu ? `${current.label} 모두 읽음` : '모두 읽음'}
          </button>
        )}
      </div>

      <PushToggle />

      <PillTabs label="알림 메뉴" countLabel="안 읽음" tabs={tabs} value={menu}
        onChange={(key) => setParams(key ? { menu: key } : {}, { replace: true })} />

      <NotificationList key={`${menu}-${version}`} menu={menu} menus={menus} />
    </div>
  );
}

/** 탭 하나의 목록. 탭을 바꾸면 새로 만들어져 처음부터 불러온다 */
function NotificationList({ menu, menus }) {
  const [items, setItems] = useState([]);
  const [page, setPage] = useState(0);
  const [last, setLast] = useState(true);
  const [loading, setLoading] = useState(true);
  const navigate = useNavigate();

  const load = useCallback((p) => getNotifications(p, PAGE_SIZE, undefined, menu)
    .then((data) => {
      const content = data?.content || [];
      setItems((prev) => (p === 0 ? content : [...prev, ...content]));
      setLast(data?.last ?? true);
      setPage(p);
    })
    .catch(() => {})
    .finally(() => setLoading(false)), [menu]);

  useEffect(() => { load(0); }, [load]);

  const open = async (n) => {
    if (!n.read) {
      try {
        await markNotificationRead(n.notificationId);
        setItems((prev) => prev.map((x) => (x.notificationId === n.notificationId ? { ...x, read: true } : x)));
        notifyBell();
      } catch {
        /* interceptor */
      }
    }
    if (n.linkUrl) navigate(n.linkUrl);
  };

  if (loading && items.length === 0) return <div className="flex justify-center py-20"><Spinner size="lg" /></div>;
  if (items.length === 0) {
    return <EmptyState message={menu ? `${menus.find((m) => m.key === menu).label} 알림이 없습니다.` : '받은 알림이 없습니다.'} />;
  }

  return (
    <>
      <ul className="bg-white rounded-2xl border border-slate-200 shadow-sm divide-y divide-slate-100 overflow-hidden">
        {items.map((n) => {
          const menuLabel = !menu && menus.find((m) => m.key === n.menu)?.label;
          return (
            <li key={n.notificationId}>
              <button type="button" onClick={() => open(n)} className={`w-full text-left px-4 py-3 flex gap-3 hover:bg-slate-50 ${n.read ? '' : 'bg-indigo-50/40'}`}>
                <span className={`mt-1.5 w-2 h-2 rounded-full shrink-0 ${n.read ? 'bg-transparent' : 'bg-indigo-500'}`} />
                <span className="min-w-0 flex-1">
                  <span className={`block text-sm ${n.read ? 'text-slate-600' : 'font-semibold text-slate-800'}`}>{n.title}</span>
                  {n.message && <span className="block text-xs text-slate-500 mt-0.5">{n.message}</span>}
                  <span className="flex items-center gap-2 text-[11px] text-slate-400 mt-1.5">
                    {menuLabel && <span className="px-2 py-0.5 rounded-full bg-slate-100 text-slate-600">{menuLabel}</span>}
                    {timeAgo(n.createdAt)}
                  </span>
                </span>
              </button>
            </li>
          );
        })}
      </ul>

      {!last && (
        <button type="button" onClick={() => { setLoading(true); load(page + 1); }} disabled={loading}
          className="w-full py-2.5 text-sm font-semibold rounded-xl border border-slate-200 text-slate-600 hover:bg-slate-50 disabled:opacity-50">
          {loading ? '불러오는 중...' : '더 보기'}
        </button>
      )}
    </>
  );
}
