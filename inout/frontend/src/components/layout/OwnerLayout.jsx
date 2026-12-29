import { useEffect, useState, useCallback } from 'react';
import { Outlet, useNavigate, useLocation } from 'react-router-dom';
import NotificationBell from '../common/NotificationBell';
import InstallAppBanner from '../common/InstallAppBanner';
import TopNav from './TopNav';
import SideNav from './SideNav';
import AssistantProvider from '../assistant/AssistantProvider';
import AssistantLauncher from '../assistant/AssistantLauncher';
import { OWNER_MENU } from './navMenus';
import { logout } from '../../api/authApi';
import { getOwnerDashboardSummary } from '../../api/dashboardOwnerApi';
import ChargeModal from '../deposit/ChargeModal';
import {
  dispatchHeaderRefresh,
  subscribeHeaderRefresh,
  formatWon,
  parseJwtPayload,
} from '../../utils/headerSync';
import { clearSession } from '../../utils/session';
import { detachPush, syncPush } from '../../utils/push';
import { confirmDialog } from '../../utils/dialog';
import { clearAuthImageCache } from '../../utils/authImageCache';

/** 점주 레이아웃: 상단 메뉴 + 가운데 본문 */
export default function OwnerLayout() {
  const navigate = useNavigate();
  const location = useLocation();
  const [user, setUser] = useState(null);
  const [summary, setSummary] = useState(null);
  const [chargeOpen, setChargeOpen] = useState(false);

  const loadSummary = useCallback(() => {
    getOwnerDashboardSummary()
      .then(setSummary)
      .catch(() => setSummary(null));
  }, []);

  /** Outlet 자식에 넘기는 콜백 — 매 렌더마다 새 함수가 되면 예치금 페이지 load 의존성이 깨져 무한 로딩됨 */
  const refreshSummary = useCallback(() => {
    loadSummary();
  }, [loadSummary]);

  useEffect(() => {
    const payload = parseJwtPayload();
    if (!payload) {
      navigate('/login', { replace: true });
      return;
    }
    const email = payload.sub || payload.email || '점주';
    setUser({ email, initial: email.charAt(0).toUpperCase() });
    loadSummary();
  }, [navigate, loadSummary, location.pathname]);

  useEffect(() => subscribeHeaderRefresh(() => loadSummary()), [loadSummary]);

  useEffect(() => { syncPush(); }, []);

  const handleLogout = async () => {
    if (!await confirmDialog('로그아웃 하시겠습니까?')) return;
    try {
      await detachPush();
      await logout();
    } catch {
      /* ignore */
    } finally {
      clearSession();
      clearAuthImageCache(); // 다음에 같은 탭으로 로그인하는 사람에게 사진 임시 주소가 남지 않게
      navigate('/login', { replace: true });
    }
  };

  const ownerName = summary?.ownerName || user?.email || '점주';
  const storeName = summary?.storeName || '매장';
  const depositBalance = summary?.depositBalance ?? 0;

  const utility = (
    <>
      <span>{storeName}</span>
      <span className="flex items-center gap-2">
        예치금 <b className="font-semibold text-slate-900 tabular-nums">{formatWon(depositBalance)}</b>
        <button type="button" onClick={() => setChargeOpen(true)}
          className="px-2 py-0.5 text-[11px] rounded-full border border-indigo-600 text-indigo-600 hover:bg-indigo-50">
          충전하기
        </button>
      </span>
      <span className="text-slate-900">{ownerName} 점주님</span>
    </>
  );

  const logoutButton = (
    <button type="button" onClick={handleLogout}
      className="shrink-0 whitespace-nowrap px-2.5 sm:px-4 py-1.5 text-[13px] sm:text-sm rounded-full border border-indigo-600 text-indigo-600 hover:bg-indigo-50">
      로그아웃
    </button>
  );

  return (
    <div className="min-h-screen bg-white">
      <TopNav
        menu={OWNER_MENU}
        utility={utility}
        actions={<><NotificationBell basePath="/owner" />{logoutButton}</>}
      />
      <main className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pt-5 sm:pt-8 pb-24 lg:flex lg:gap-10">
        <SideNav menu={OWNER_MENU} />
        <div className="min-w-0 flex-1">
          <InstallAppBanner />
          <Outlet context={{ summary, refreshSummary }} />
        </div>
      </main>

      <ChargeModal
        key={chargeOpen ? 'open' : 'closed'}
        open={chargeOpen}
        balance={depositBalance}
        onClose={() => setChargeOpen(false)}
        onSuccess={() => {
          refreshSummary();
          dispatchHeaderRefresh({ role: 'OWNER' });
        }}
      />

      {/* Outlet 바깥에 두어 화면을 옮겨도 대화가 이어진다 */}
      <AssistantProvider>
        <AssistantLauncher />
      </AssistantProvider>
    </div>
  );
}
