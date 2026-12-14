import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { getStores } from '../api/adminUserApi';
import { createContract, getContracts, getWorkersWithoutContract, requestContractWriting } from '../api/contractApi';
import EmptyState from '../components/common/EmptyState';
import ListSearch from '../components/common/ListSearch';
import Pagination from '../components/common/Pagination';
import Spinner from '../components/common/Spinner';
import ContractTable from '../components/contract/ContractTable';
import { Toast } from '../utils/toast';

const PAGE_SIZE = 10;
const TABS = [
  { key: 'ALL', label: '전체', statuses: [] },
  { key: 'OWNER', label: '점주 서명 대기', statuses: ['WAITING_OWNER'] },
  { key: 'WORKER', label: '직원 서명 대기', statuses: ['WAITING_WORKER'] },
  { key: 'SIGNED', label: '체결', statuses: ['SIGNED'] },
  { key: 'PAST', label: '지난 계약 · 취소', statuses: ['REPLACED', 'CANCELLED'] },
];
const OPEN = ['DRAFT', 'WAITING_WORKER', 'WAITING_OWNER'];
const VIEW = {
  emp: { title: 'text-xl font-bold text-slate-800', desc: '내 근로계약서를 쓰고 서명합니다. 서명이 끝난 계약서는 언제든 다시 보고 인쇄할 수 있습니다.' },
  owner: { title: 'text-3xl font-normal text-slate-900', desc: '직원이 쓴 계약서를 확인하고 서명합니다. 고칠 것이 있으면 고쳐서 다시 보낼 수 있습니다.' },
  admin: { title: 'text-xl font-bold text-slate-800', desc: '모든 매장의 근로계약서를 보고 고칩니다. 고치면 직원과 점주가 다시 서명해야 하고, 본사는 서명하지 않습니다.' },
};

/** 점주: 계약서를 쓰지 않은 직원에게 작성해 달라고 알린다 */
function MissingWorkers() {
  const [workers, setWorkers] = useState([]);
  const [asked, setAsked] = useState(new Set());
  useEffect(() => { getWorkersWithoutContract().then((d) => setWorkers(d || [])).catch(() => {}); }, []);
  if (workers.length === 0) return null;
  const ask = async (w) => {
    try {
      await requestContractWriting(w.userId);
      setAsked((prev) => new Set(prev).add(w.userId));
      Toast.success(`${w.name} 님에게 작성을 요청했습니다.`);
    } catch { /* interceptor */ }
  };
  return (
    <section className="rounded-2xl border border-amber-200 bg-amber-50 px-5 py-4">
      <h3 className="text-sm font-bold text-amber-900">근로계약서가 없는 직원 {workers.length}명</h3>
      <p className="mt-0.5 text-sm text-amber-800">일을 시작하기 전에 계약서를 쓰고 직원에게 주는 것은 사업주의 의무입니다.</p>
      <ul className="mt-3 flex flex-wrap gap-2">
        {workers.map((w) => (
          <li key={w.userId} className="flex items-center gap-3 rounded-xl bg-white border border-amber-200 pl-4 pr-2 py-2 text-sm">
            <b className="text-slate-900">{w.name}</b>
            <button type="button" disabled={asked.has(w.userId)} onClick={() => ask(w)} aria-label={`${w.name} 님에게 작성 요청`}
              className="px-3 py-1.5 text-xs font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:bg-slate-200 disabled:text-slate-500">{asked.has(w.userId) ? '요청함' : '작성 요청'}</button>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** 근로계약서 목록 (/emp·/owner·/admin contracts). 직원은 내 것, 점주는 우리 매장, 본사는 모든 매장 */
export default function ContractListPage({ role }) {
  const navigate = useNavigate();
  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [loading, setLoading] = useState(true);
  const [creating, setCreating] = useState(false);
  const [stores, setStores] = useState([]);
  // 거르기 조건과 쪽은 주소에 둔다: 상세를 보고 뒤로 와도 보던 목록 그대로다
  const [params, setParams] = useSearchParams();
  const tabKey = TABS.some((t) => t.key === params.get('tab')) ? params.get('tab') : 'ALL';
  const page = Math.max(0, Math.floor(Number(params.get('page'))) || 0);
  const storeId = role === 'admin' ? params.get('storeId') || '' : '';
  const keyword = role === 'emp' ? '' : params.get('q') || '';
  const latest = useRef(0);
  const go = (next) => {
    const value = { tab: tabKey === 'ALL' ? '' : tabKey, storeId, q: keyword, page: 0, ...next };
    setParams(Object.fromEntries(Object.entries(value).filter(([, v]) => v).map(([k, v]) => [k, String(v)])));
  };

  const load = useCallback(() => {
    const seq = ++latest.current;
    setLoading(true);
    getContracts(role, { status: TABS.find((t) => t.key === tabKey).statuses, storeId, keyword, page, size: PAGE_SIZE })
      .then((d) => { if (seq === latest.current) setData({ content: d?.content || [], totalPages: d?.totalPages || 0, totalElements: d?.totalElements || 0 }); })
      .catch(() => { if (seq === latest.current) setData({ content: [], totalPages: 0, totalElements: 0 }); })
      .finally(() => { if (seq === latest.current) setLoading(false); });
  }, [role, tabKey, storeId, keyword, page]);
  useEffect(() => { load(); }, [load]);
  useEffect(() => { if (role === 'admin') getStores().then((s) => setStores(s || [])).catch(() => {}); }, [role]);

  const write = async () => {
    setCreating(true);
    try {
      const created = await createContract();
      navigate(`/emp/contracts/${created.id}`);
    } catch { load(); } finally { setCreating(false); }
  };
  const open = role === 'emp' && data.content.find((c) => OPEN.includes(c.status));
  const signed = role === 'emp' && data.content.some((c) => c.status === 'SIGNED');

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div className="flex items-start justify-between flex-wrap gap-3">
        <div>
          <h2 className={VIEW[role].title}>근로계약서</h2>
          <p className="mt-1 text-sm text-slate-600">{VIEW[role].desc}</p>
        </div>
        {role === 'emp' && !loading && (open ? (
          <button type="button" onClick={() => navigate(`/emp/contracts/${open.id}`)} className="px-5 py-2.5 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700">
            {open.status === 'DRAFT' ? '이어서 쓰기' : open.status === 'WAITING_WORKER' ? '확인하고 서명하기' : '보낸 계약서 보기'}
          </button>
        ) : (
          <button type="button" disabled={creating} onClick={write} className="px-5 py-2.5 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
            {signed ? '변경 계약 쓰기' : '근로계약서 쓰기'}
          </button>
        ))}
      </div>

      {role === 'owner' && <MissingWorkers />}

      {role !== 'emp' && (
        <>
          <div role="tablist" aria-label="계약서 상태" className="flex flex-wrap border-b border-slate-200">
            {TABS.map((t) => (
              <button key={t.key} type="button" role="tab" aria-selected={tabKey === t.key} onClick={() => go({ tab: t.key === 'ALL' ? '' : t.key })}
                className={`relative px-4 py-3 text-[15px] transition-colors ${tabKey === t.key ? 'text-slate-900 font-semibold' : 'text-slate-600 hover:text-slate-900'}`}>
                {t.label}<span className={`absolute left-4 right-4 -bottom-px h-[3px] bg-indigo-600 ${tabKey === t.key ? 'opacity-100' : 'opacity-0'}`} />
              </button>
            ))}
          </div>
          <ListSearch value={role === 'admin' ? { storeId, q: keyword } : { q: keyword }} onChange={go} placeholder="직원 이름"
            total={loading ? null : data.totalElements}
            selects={role === 'admin' ? [{ key: 'storeId', label: '매장', all: '모든 매장', options: stores.filter((s) => !s.name.endsWith('본사')).map((s) => [s.id, s.name]) }] : []} />
        </>
      )}

      {data.content.length === 0 ? (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm">
          {loading ? <div className="py-20 flex justify-center"><Spinner size="lg" /></div>
            : <EmptyState message={role === 'emp' ? '아직 쓴 근로계약서가 없습니다. [근로계약서 쓰기]를 눌러 시작해 주세요.' : '조건에 맞는 근로계약서가 없습니다.'} />}
        </div>
      ) : (
        <div aria-busy={loading} className={`space-y-4 transition-opacity ${loading ? 'opacity-50 pointer-events-none' : ''}`}>
          <ContractTable rows={data.content} role={role} showWorker={role !== 'emp'} showStore={role !== 'owner'} />
          <Pagination page={page} totalPages={data.totalPages} onPageChange={(p) => { go({ page: p }); window.scrollTo({ top: 0, behavior: 'smooth' }); }} />
        </div>
      )}
    </div>
  );
}
