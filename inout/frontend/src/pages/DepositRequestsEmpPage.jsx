import { useCallback, useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { getStoreChangeRequestCounts, getStoreChangeRequests } from '../api/changeRequestApi';
import { getMyDepositHistory } from '../api/depositEmpApi';
import EmptyState from '../components/common/EmptyState';
import LineTabs from '../components/common/LineTabs';
import Pagination from '../components/common/Pagination';
import Spinner from '../components/common/Spinner';
import { DepositRequestDetailModal, DepositRequestModal } from '../components/deposit/DepositRequestModals';
import { DEPOSIT_REQUEST_STATUS } from '../utils/changeRequest';
import { formatDateTime } from '../utils/stockCount';
import { Toast } from '../utils/toast';

const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;
const NONE = { content: [], totalPages: 0 };
const TABS = [
  { key: '', label: '전체', empty: '보낸 충전 요청이 없습니다.' },
  { key: 'REQUESTED', label: '요청', empty: '처리를 기다리는 충전 요청이 없습니다.', hint: '점주 확인이나 본사 승인을 기다리는 요청입니다.' },
  { key: 'FINISHED', label: '예치금 처리 완료', empty: '처리가 끝난 충전 요청이 없습니다.', hint: '충전이 끝난 요청입니다. 반려하거나 취소한 요청도 여기 있습니다.' },
];

/**
 * 직원 [예치금 → 충전 요청]: 같은 매장 직원들이 점주에게 보낸 충전 요청과 처리 결과.
 * 보는 탭과 쪽은 주소에 둔다. 누르면 내용이 열리고, 내가 보낸 요청은 점주 확인 전이면 취소할 수 있다.
 */
export default function DepositRequestsEmpPage() {
  const [params, setParams] = useSearchParams();
  const tab = TABS.find((t) => t.key === params.get('step')) || TABS[0];
  const step = tab.key;
  const mineOnly = params.get('mine') === '1';
  const page = Math.max(0, Math.floor(Number(params.get('page'))) || 0);
  const [data, setData] = useState(null);
  const [counts, setCounts] = useState({});
  const [opened, setOpened] = useState(null);
  const [balance, setBalance] = useState(null);   // 값이 있으면 충전 요청 창을 연다
  const latest = useRef(0);   // 늦게 온 예전 조건의 응답이 지금 목록을 덮지 않게 한다

  /** 조건을 바꾸면 첫 쪽으로 간다 */
  const go = (next) => setParams((prev) => Object.fromEntries(
    Object.entries({ ...Object.fromEntries(prev), page: '', ...next }).filter(([, v]) => v)));

  const load = useCallback(() => {
    const seq = ++latest.current;
    getStoreChangeRequests({ view: 'DEPOSIT', step, mineOnly }, page)
      .then((d) => { if (seq === latest.current) setData(d || NONE); })
      .catch(() => { if (seq === latest.current) setData(NONE); });
    getStoreChangeRequestCounts({ view: 'DEPOSIT', mineOnly })
      .then((c) => { if (seq === latest.current) setCounts(c || {}); }).catch(() => {});
  }, [step, mineOnly, page]);
  useEffect(() => { load(); }, [load]);

  const openForm = () => getMyDepositHistory(0, 1).then((d) => setBalance(d?.currentBalance ?? 0)).catch(() => {});
  const countOf = (key) => (key ? counts[key] || 0 : (counts.REQUESTED || 0) + (counts.FINISHED || 0));

  return (
    <div className="space-y-4 max-w-3xl mx-auto">
      <div className="flex items-end justify-between gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">충전 요청</h2>
          <p className="text-sm text-slate-500 mt-0.5 break-keep">우리 매장 직원이 점주에게 보낸 예치금 충전 요청입니다. 점주가 확인해 카드로 바로 충전하거나, 본사에 신청해 승인되면 충전됩니다.</p>
        </div>
        <button type="button" onClick={openForm} className="shrink-0 px-4 py-2.5 text-sm font-semibold bg-slate-800 text-white rounded-xl hover:bg-slate-900">충전 요청하기</button>
      </div>

      <LineTabs label="처리 상태" value={step} onChange={(key) => go({ step: key })} tabs={TABS.map((t) => ({ ...t, count: countOf(t.key) }))} />

      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <p className="text-sm text-slate-600 break-keep">{tab.hint}</p>
        <label className="ml-auto flex items-center gap-2 text-sm text-slate-600">
          <input type="checkbox" checked={mineOnly} onChange={(e) => go({ mine: e.target.checked ? '1' : '' })} /> 내가 보낸 것만
        </label>
      </div>

      {!data ? (
        <div className="flex justify-center py-20"><Spinner size="lg" /></div>
      ) : data.content.length === 0 ? (
        <EmptyState message={tab.empty} />
      ) : (
        <ul className="space-y-2">
          {data.content.map((r) => {
            const meta = DEPOSIT_REQUEST_STATUS[r.status] || { label: r.statusLabel, cls: 'bg-slate-100 text-slate-700' };
            return (
              <li key={r.requestId}>
                <button type="button" onClick={() => setOpened(r)}
                  className="w-full text-left px-4 py-3 bg-white rounded-2xl border border-slate-200 shadow-sm hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500">
                  <span className="flex items-center justify-between gap-3">
                    <span className={`text-base font-semibold tabular-nums ${r.status === 'CANCELLED' ? 'text-slate-400 line-through' : 'text-slate-800'}`}>{won(r.amount)}</span>
                    <span className={`shrink-0 px-2.5 py-1 text-xs font-semibold rounded-full ${meta.cls}`}>{meta.label}</span>
                  </span>
                  <span className="block mt-1 text-xs text-slate-500"><b className="font-semibold text-slate-700">직원 {r.requesterName}</b> · {formatDateTime(r.createdAt)} 요청</span>
                  {r.responseMessage && (
                    <span className="block mt-2 px-3 py-2 text-xs rounded-xl break-keep bg-slate-50 text-slate-700">{r.handledByName ? <b>{r.handledByName}: </b> : null}{r.responseMessage}</span>
                  )}
                </button>
              </li>
            );
          })}
        </ul>
      )}

      {data && <Pagination page={page} totalPages={data.totalPages} onPageChange={(p) => go({ page: p })} />}

      {opened && (
        <DepositRequestDetailModal request={opened} onClose={() => setOpened(null)}
          onCancelled={() => { setOpened(null); load(); }} onStale={load} />
      )}
      {balance != null && (
        <DepositRequestModal balance={balance} onClose={() => setBalance(null)}
          onSent={() => { setBalance(null); Toast.success('점주에게 충전 요청을 보냈습니다.'); if (step || page) go({ step: '' }); else load(); }} />
      )}
    </div>
  );
}
