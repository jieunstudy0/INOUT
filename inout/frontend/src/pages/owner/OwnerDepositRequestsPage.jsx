import { useState, useEffect, useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import { getChangeRequestInbox, changeRequestStatus } from '../../api/changeRequestApi';
import { getNotifications, markNotificationRead } from '../../api/notificationApi';
import { Toast } from '../../utils/toast';
import { formatDateTime } from '../../utils/stockCount';
import Spinner from '../../components/common/Spinner';
import EmptyState from '../../components/common/EmptyState';
import AutoGrowTextarea from '../../components/common/AutoGrowTextarea';

/**
 * 직원 충전 요청 알림만 고른다 (링크가 이 화면인 알림). [요청·소통 → 알림]에는 모든 업무 알림이 오고,
 * 이 화면에는 그중 직원 충전 요청 알림만 온다. 같은 알림 한 건이라 한쪽에서 읽으면 다른 쪽도 읽음이 된다.
 */
const CHARGE_REQUEST_LINK = '/owner/deposit/requests';
const isChargeRequestAlert = (n) => n.linkUrl === CHARGE_REQUEST_LINK;
const notifyBell = () => window.dispatchEvent(new Event('inout:notifications-changed'));

const STATUS = {
  REQUESTED: { label: '확인 필요', cls: 'bg-indigo-600 text-white' },
  IN_PROGRESS: { label: '본사 승인 대기', cls: 'bg-indigo-50 text-indigo-700 border border-indigo-200' },
  DONE: { label: '충전 완료', cls: 'bg-slate-100 text-slate-700' },
  REJECTED: { label: '반려', cls: 'bg-slate-100 text-slate-500' },
  CANCELLED: { label: '직원이 취소', cls: 'bg-white text-slate-400 border border-slate-200' },
};
const isOpen = (r) => r.status === 'REQUESTED' || r.status === 'IN_PROGRESS';

function timeAgo(value) {
  if (!value) return '';
  const diff = (Date.now() - new Date(value).getTime()) / 1000;
  if (diff < 60) return '방금';
  if (diff < 3600) return `${Math.floor(diff / 60)}분 전`;
  if (diff < 86400) return `${Math.floor(diff / 3600)}시간 전`;
  if (diff < 86400 * 7) return `${Math.floor(diff / 86400)}일 전`;
  return new Date(value).toLocaleDateString('ko-KR');
}

/** 점주 — 예치금 → 직원 충전 요청. 직원이 보낸 충전 요청과 그 알림을 한곳에서 보고, 본사 신청·반려까지 처리한다. */
export default function OwnerDepositRequestsPage() {
  const navigate = useNavigate();
  const [requests, setRequests] = useState([]);
  const [alerts, setAlerts] = useState([]);
  const [loading, setLoading] = useState(true);
  const [onlyOpen, setOnlyOpen] = useState(true);
  const [rejectingId, setRejectingId] = useState(null);
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    setLoading(true);
    Promise.all([
      getChangeRequestInbox({ category: 'DEPOSIT_CHARGE' }),
      getNotifications(0, 10, CHARGE_REQUEST_LINK),
    ])
      .then(([inbox, noti]) => {
        setRequests(inbox?.content || []);
        // 서버가 거르지만, 예전 서버처럼 조건을 무시하고 전체를 주더라도 다른 업무 알림이 섞이지 않게 한 번 더 거른다
        setAlerts((noti?.content || []).filter(isChargeRequestAlert));
      })
      .catch(() => {})
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => { load(); }, [load]);

  const readAlert = async (n) => {
    if (n.read) return;
    try {
      await markNotificationRead(n.notificationId);
      setAlerts((prev) => prev.map((x) => (x.notificationId === n.notificationId ? { ...x, read: true } : x)));
      notifyBell();
    } catch { /* interceptor */ }
  };

  const readAllAlerts = async () => {
    const unread = alerts.filter((n) => !n.read);
    try {
      await Promise.all(unread.map((n) => markNotificationRead(n.notificationId)));
      setAlerts((prev) => prev.map((x) => ({ ...x, read: true })));
      notifyBell();
    } catch { /* interceptor */ }
  };

  const applyToHq = (r) => navigate(`/owner/deposit?charge=${r.amount}&request=${r.requestId}`,
    { state: { reason: `직원 요청(${r.requesterName}): ${r.content}`, requesterName: r.requesterName } });

  const reject = async (r) => {
    const msg = reason.trim();
    if (!msg) {
      Toast.warning('반려 사유를 입력해 주세요. 직원에게 그대로 보입니다.');
      return;
    }
    setBusy(true);
    try {
      await changeRequestStatus(r.requestId, 'REJECTED', msg);
      Toast.success('충전 요청을 반려했습니다.');
      setRejectingId(null);
      setReason('');
      load();
    } catch (err) {
      if (err?.resultCode === 'ALREADY_PROCESSED') load();
    } finally {
      setBusy(false);
    }
  };

  const visible = onlyOpen ? requests.filter(isOpen) : requests;
  const waiting = requests.filter((r) => r.status === 'REQUESTED');
  const waitingSum = waiting.reduce((s, r) => s + Number(r.amount || 0), 0);
  const unreadCount = alerts.filter((n) => !n.read).length;

  return (
    <div className="space-y-6 max-w-5xl mx-auto">
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-3">
        <div>
          <h2 className="text-2xl text-slate-900">직원 충전 요청</h2>
          <p className="text-sm text-slate-500 mt-1">
            직원이 보낸 예치금 충전 요청입니다. 확인한 뒤 카드로 바로 충전하거나 본사에 충전을 신청하고, 필요 없으면 사유를 적어 반려하세요.
          </p>
        </div>
        <button type="button" onClick={load}
          className="self-start sm:self-auto px-4 py-2 text-sm rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">
          새로고침
        </button>
      </div>

      <div className="grid grid-cols-2 gap-4 max-w-xl">
        <div className="rounded-[10px] bg-indigo-50 px-5 py-4">
          <p className="text-sm text-slate-600">확인할 요청</p>
          <p className="mt-1 text-2xl font-semibold text-indigo-700">{waiting.length}건</p>
        </div>
        <div className="rounded-[10px] bg-slate-50 px-5 py-4">
          <p className="text-sm text-slate-600">요청 금액 합계</p>
          <p className="mt-1 text-2xl font-semibold text-slate-900 tabular-nums">{waitingSum.toLocaleString('ko-KR')}원</p>
        </div>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_20rem] gap-6 items-start">
        {/* 요청 목록 */}
        <section className="space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="text-base text-slate-900">요청 내역</h3>
            <label className="flex items-center gap-2 text-xs text-slate-600">
              <input type="checkbox" checked={onlyOpen} onChange={(e) => setOnlyOpen(e.target.checked)} /> 처리 중인 것만
            </label>
          </div>

          {loading ? (
            <div className="flex justify-center py-16"><Spinner size="lg" /></div>
          ) : visible.length === 0 ? (
            <EmptyState message={onlyOpen ? '처리할 충전 요청이 없습니다.' : '받은 충전 요청이 없습니다.'} />
          ) : (
            <ul className="space-y-3">
              {visible.map((r) => {
                const meta = STATUS[r.status] || { label: r.statusLabel, cls: 'bg-slate-100 text-slate-600' };
                return (
                  <li key={r.requestId} className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
                    <div className="flex items-start justify-between gap-3">
                      <div className="min-w-0">
                        <p className="text-lg font-semibold text-slate-900 tabular-nums">{Number(r.amount || 0).toLocaleString('ko-KR')}원</p>
                        <p className="text-xs text-slate-500 mt-0.5">{r.requesterName} · {formatDateTime(r.createdAt)}</p>
                      </div>
                      <span className={`shrink-0 px-2.5 py-1 text-xs font-semibold rounded-full ${meta.cls}`}>{meta.label}</span>
                    </div>
                    <p className="text-sm text-slate-700 whitespace-pre-wrap break-keep">{r.content}</p>
                    {r.responseMessage && (
                      <p className="text-xs px-3 py-2 rounded-xl bg-indigo-50/60 text-slate-600 break-keep">
                        {r.handledByName ? <b>{r.handledByName}: </b> : null}{r.responseMessage}
                      </p>
                    )}

                    {r.canHandle && r.status === 'REQUESTED' && (
                      rejectingId === r.requestId ? (
                        <div className="space-y-2">
                          <AutoGrowTextarea minRows={2} maxLength={255} autoFocus value={reason}
                            onChange={(e) => setReason(e.target.value)}
                            placeholder="반려 사유 (필수, 직원에게 보입니다)"
                            className="w-full px-3 py-2 text-sm border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
                          <div className="flex justify-end gap-2">
                            <button type="button" disabled={busy} onClick={() => { setRejectingId(null); setReason(''); }}
                              className="px-4 py-2 text-xs rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">취소</button>
                            <button type="button" disabled={busy || !reason.trim()} onClick={() => reject(r)}
                              className="px-4 py-2 text-xs font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
                              {busy ? '처리 중...' : '반려하기'}
                            </button>
                          </div>
                        </div>
                      ) : (
                        <div className="flex gap-2">
                          <button type="button" onClick={() => applyToHq(r)}
                            className="flex-1 py-2.5 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700">
                            {Number(r.amount || 0).toLocaleString('ko-KR')}원 충전하기
                          </button>
                          <button type="button" onClick={() => { setRejectingId(r.requestId); setReason(''); }}
                            className="px-5 py-2.5 text-sm font-semibold rounded-full border border-indigo-300 text-indigo-700 hover:bg-indigo-50">
                            반려
                          </button>
                        </div>
                      )
                    )}
                    {r.status === 'IN_PROGRESS' && (
                      <p className="text-xs text-slate-500">본사에 충전을 신청했습니다. 본사가 승인·반려하면 직원에게도 자동으로 알려집니다.</p>
                    )}
                  </li>
                );
              })}
            </ul>
          )}
        </section>

        {/* 이 업무의 알림 — [요청·소통 → 알림]과 같은 알림이다 */}
        <section className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
          <div className="px-5 py-4 border-b border-slate-100 flex items-center justify-between gap-2">
            <div>
              <h3 className="text-base text-slate-900">직원 충전 요청 알림 {unreadCount > 0 && <span className="ml-1 px-1.5 py-0.5 rounded-full text-[11px] bg-indigo-600 text-white align-middle">{unreadCount}</span>}</h3>
              <p className="text-xs text-slate-500 mt-0.5">직원이 보낸 충전 요청 알림만 모았습니다. [알림]에서 읽으면 여기도 읽음이 됩니다.</p>
            </div>
            {unreadCount > 0 && (
              <button type="button" onClick={readAllAlerts} className="shrink-0 text-xs text-indigo-700 underline underline-offset-2">모두 읽음</button>
            )}
          </div>
          {alerts.length === 0 ? (
            <p className="px-5 py-8 text-sm text-center text-slate-400">알림이 없습니다.</p>
          ) : (
            <ul className="divide-y divide-slate-100">
              {alerts.map((n) => (
                <li key={n.notificationId}>
                  <button type="button" onClick={() => readAlert(n)}
                    className={`w-full text-left px-5 py-3 flex gap-3 hover:bg-slate-50 ${n.read ? '' : 'bg-indigo-50/40'}`}>
                    <span className={`mt-1.5 w-2 h-2 rounded-full shrink-0 ${n.read ? 'bg-transparent' : 'bg-indigo-500'}`} />
                    <span className="min-w-0 flex-1">
                      <span className={`block text-sm ${n.read ? 'text-slate-600' : 'font-semibold text-slate-800'}`}>{n.title}</span>
                      {n.message && <span className="block text-xs text-slate-500 mt-0.5 truncate">{n.message}</span>}
                      <span className="block text-[11px] text-slate-400 mt-1">{timeAgo(n.createdAt)}</span>
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </section>
      </div>
    </div>
  );
}
