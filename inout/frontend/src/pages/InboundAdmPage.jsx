import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { triggerAiAutoOrderAnalysis } from '../api/aiApi';
import { getInboundList } from '../api/inboundApi';
import EmptyState from '../components/common/EmptyState';
import ListSearch from '../components/common/ListSearch';
import Spinner from '../components/common/Spinner';
import { INBOUND_STAGE, INBOUND_TABS } from '../utils/inboundStage';
import { costWon } from '../utils/sales';
import { Toast } from '../utils/toast';

const day = (v) => (v ? new Date(v).toLocaleDateString('ko-KR', { month: 'numeric', day: 'numeric' }) : '-');
const KINDS = [['', '전체'], ['ai', 'AI 초안'], ['sent', '보낸 요청']];
const EMPTY = {
  request: '공장이나 협력사의 답을 기다리는 입고 요청이 없습니다.',
  expected: '받아들여진 입고 요청이 없습니다.',
  completed: '입고를 마친 요청이 없습니다.',
  closed: '취소되거나 거절된 요청이 없습니다.',
};

function InboundTable({ rows, tab }) {
  const navigate = useNavigate();
  const dateHead = { expected: '입고 예정일', completed: '입고한 날' }[tab];
  const td = 'px-4 py-3.5 align-middle text-sm';
  return (
    <div className="bg-white rounded-2xl border border-slate-200 overflow-x-auto">
      <table className="min-w-full divide-y divide-slate-200">
        <thead className="bg-slate-50">
          <tr>
            {['요청번호', '입고할 품목', '공장 · 협력사', '작성', '요청한 날', ...(dateHead ? [dateHead] : []), '금액', '상태'].map((h) => (
              <th key={h} className={`px-4 py-3 text-xs font-semibold text-slate-500 whitespace-nowrap ${h === '금액' ? 'text-right' : 'text-left'}`}>{h}</th>
            ))}
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {rows.map((r) => (
            <tr key={r.id} onClick={() => navigate(`/admin/inbound/${r.id}`)} className="cursor-pointer hover:bg-indigo-50/40 transition-colors">
              <td className={td}>
                <Link to={`/admin/inbound/${r.id}`} onClick={(e) => e.stopPropagation()} aria-label={`입고 요청 #${r.id} 상세`}
                  className="font-bold text-indigo-700 hover:underline underline-offset-4">#{r.id}</Link>
              </td>
              <td className={`${td} min-w-[180px]`}>
                <p className="font-semibold text-slate-800">
                  {r.firstItemName || '품목 없음'}{r.itemCount > 1 && <span className="font-normal text-slate-500"> 외 {r.itemCount - 1}개</span>}
                </p>
                <p className="mt-0.5 text-xs text-slate-500">모두 {r.totalQuantity.toLocaleString()}개</p>
              </td>
              <td className={`${td} whitespace-nowrap`}>
                <p className="text-slate-800">{r.supplierName}</p>
                <p className={`mt-0.5 text-xs ${r.production ? 'text-amber-700' : 'text-slate-500'}`}>{r.production ? '자체 공장' : '협력사'}</p>
              </td>
              <td className={`${td} whitespace-nowrap`}>
                <p className={r.ai ? 'text-teal-700 font-semibold' : 'text-slate-800'}>{r.ai ? 'AI 초안' : '직접 작성'}</p>
                {!r.ai && <p className="mt-0.5 text-xs text-slate-500">{r.requesterName}</p>}
              </td>
              <td className={`${td} text-slate-600 whitespace-nowrap`}>{day(r.requestedAt)}</td>
              {dateHead && <td className={`${td} text-slate-600 whitespace-nowrap`}>{day(tab === 'completed' ? r.completedAt : r.expectedAt)}</td>}
              <td className={`${td} text-right text-slate-800 tabular-nums whitespace-nowrap`}>
                <span className={r.totalCost == null ? 'text-slate-500' : ''}>{costWon(r.totalCost)}</span>
                {r.totalCost != null && r.unknownCostCount > 0 && <p className="mt-0.5 text-xs text-slate-500">원가 없는 품목 {r.unknownCostCount}개 뺌</p>}
                {r.totalCost != null && r.production && <p className="mt-0.5 text-xs text-slate-500">생산 원가</p>}
              </td>
              <td className={td}>
                <span className={`inline-flex px-2.5 py-0.5 rounded-full text-xs font-semibold border ${INBOUND_STAGE[r.stage].cls}`}>{r.statusLabel}</span>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/**
 * 본사 [상품·재고 › 입고] (/admin/inbound) — 본사가 공장·협력사에 낸 입고 요청만. 매장 발주([발주 관리])와는 목록도 상세도 따로다.
 * 첫 탭은 아직 받아들여지지 않은 요청(직접 쓴 요청서 + AI 초안)이다.
 */
export default function InboundAdmPage() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const tab = INBOUND_TABS.find((t) => t.key === params.get('tab')) || INBOUND_TABS[0];
  const kind = tab.key === 'request' && KINDS.some(([k]) => k === params.get('kind')) ? params.get('kind') || '' : '';
  const keyword = params.get('q') || '';
  const latest = useRef(0);   // 늦게 온 예전 조건의 응답이 지금 목록을 덮지 않게 한다
  const [data, setData] = useState({ key: null, counts: {}, rows: [] });
  const [aiRunning, setAiRunning] = useState(false);

  const listKey = `${tab.key}:${keyword}`;
  const load = useCallback(() => {
    const seq = ++latest.current;
    return getInboundList(tab.stages, keyword)
      .then((d) => { if (seq === latest.current) setData({ key: listKey, counts: d.counts || {}, rows: d.rows || [] }); })
      .catch(() => { if (seq === latest.current) setData((prev) => ({ ...prev, key: listKey, rows: [] })); });
  }, [tab, keyword, listKey]);
  useEffect(() => { load(); }, [load]);

  const go = (next) => setParams(Object.fromEntries(Object.entries({ tab: tab.key === 'request' ? '' : tab.key, kind, q: keyword, ...next }).filter(([, v]) => v)));
  const countOf = (stages) => stages.reduce((sum, s) => sum + (data.counts[s] || 0), 0);

  const makeAiDraft = async () => {
    setAiRunning(true);
    try {
      const res = await triggerAiAutoOrderAnalysis();
      // AI 응답을 받지 못해 규칙 계산으로 만든 초안이면 알 수 있게 주의 알림으로 띄운다
      (res?.ruleBased ? Toast.warning : Toast.success)(res?.message || 'AI 입고 초안을 만들었습니다.');
      if ((res?.savedCount ?? 0) > 0) go({ tab: '', kind: 'ai', q: '' });
      await load();
    } catch {
      /* 실패 안내는 인터셉터가 띄운다 */
    } finally {
      setAiRunning(false);
    }
  };

  const rows = data.rows.filter((r) => kind === '' || (kind === 'ai' ? r.stage === 'DRAFT' : r.stage === 'REQUESTED'));
  const loading = data.key !== listKey;

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div>
        <h2 className="text-xl font-bold text-slate-800">입고</h2>
        <p className="text-sm text-slate-500 mt-0.5">본사가 공장과 협력사에 낸 입고 요청과, 본사 창고에 들어온 물건을 봅니다.</p>
      </div>
      <div className="flex items-center gap-2 flex-wrap">
        <button type="button" onClick={makeAiDraft} disabled={aiRunning}
          className="flex items-center gap-1.5 px-4 py-2.5 text-sm font-semibold rounded-xl bg-emerald-600 text-white hover:bg-emerald-700 disabled:opacity-60">
          {aiRunning && <Spinner size="sm" className="text-white" />}{aiRunning ? 'AI가 재고를 보는 중...' : 'AI 입고 초안 만들기'}
        </button>
        <button type="button" onClick={load} className="px-4 py-2.5 text-sm font-medium rounded-xl bg-white border border-slate-200 text-slate-600 hover:bg-slate-50">새로고침</button>
        <button type="button" onClick={() => navigate('/admin/inbound/new')}
          className="ml-auto px-4 py-2.5 text-sm font-semibold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700">+ 입고 요청 작성</button>
      </div>

      <div role="tablist" aria-label="입고 단계" className="flex flex-wrap border-b border-slate-200">
        {INBOUND_TABS.map((t) => {
          const on = t.key === tab.key;
          return (
            <button key={t.key} type="button" role="tab" aria-selected={on} onClick={() => go({ tab: t.key === 'request' ? '' : t.key, kind: '' })}
              className={`relative px-4 py-3 text-[15px] transition-colors ${on ? 'text-slate-900 font-semibold' : 'text-slate-600 hover:text-slate-900'}`}>
              {t.label}
              <span className={`ml-1.5 text-sm tabular-nums ${on ? 'text-indigo-600' : 'text-slate-400'}`}>{countOf(t.stages)}</span>
              <span className={`absolute left-4 right-4 -bottom-px h-[3px] bg-indigo-600 transition-opacity ${on ? 'opacity-100' : 'opacity-0'}`} />
            </button>
          );
        })}
      </div>

      <div className="flex items-center justify-between gap-3 flex-wrap">
        <p className="text-sm text-slate-500">{tab.desc}</p>
        {tab.key === 'request' && (
          <div className="flex gap-2" role="group" aria-label="요청 종류">
            {KINDS.map(([k, label]) => (
              <button key={label} type="button" aria-pressed={kind === k} onClick={() => go({ kind: k })}
                className={`px-3.5 py-1.5 text-sm font-semibold rounded-full border ${kind === k ? 'bg-indigo-600 border-indigo-600 text-white' : 'bg-white border-slate-300 text-slate-600 hover:bg-slate-50'}`}>
                {label}{k === 'ai' ? ` ${data.counts.DRAFT || 0}` : k === 'sent' ? ` ${data.counts.REQUESTED || 0}` : ''}
              </button>
            ))}
          </div>
        )}
      </div>

      <ListSearch value={{ q: keyword }} onChange={go} placeholder="요청번호, 품목, 공장·협력사, 작성자" total={loading ? null : rows.length} />

      {loading ? <div className="py-20 flex justify-center"><Spinner size="lg" /></div>
        : rows.length === 0 ? <div className="bg-white rounded-2xl border border-slate-200"><EmptyState message={keyword ? `이 탭에는 '${keyword}'(으)로 찾은 요청이 없습니다.` : EMPTY[tab.key]} /></div>
          : <InboundTable rows={rows} tab={tab.key} />}
    </div>
  );
}
