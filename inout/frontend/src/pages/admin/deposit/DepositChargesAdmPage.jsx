import { useState, useEffect, useCallback } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { getPendingChargeRequests } from '../../../api/adminDepositApi';
import ListSearch from '../../../components/common/ListSearch';
import Spinner from '../../../components/common/Spinner';
import EmptyState from '../../../components/common/EmptyState';
import { DepositPageHeader } from '../../../components/deposit/DepositShared';

/**
 * 본사 — 충전 승인 대기. 점주가 사유와 함께 보낸 충전 신청 목록.
 * 돈이 걸린 처리라 목록에서 바로 승인·반려하지 않는다. 줄을 누르면 상세 페이지에서 신청 내용·매장 잔액을 보고
 * 승인(금액 조정 가능)·반려한 뒤 최종 확인 창을 한 번 더 거친다.
 */
export default function DepositChargesAdmPage() {
  const navigate = useNavigate();
  const [charges, setCharges] = useState([]);
  const [loading, setLoading] = useState(true);

  const load = useCallback(() => {
    setLoading(true);
    getPendingChargeRequests()
      .then((data) => setCharges(Array.isArray(data) ? data : []))
      .catch(() => setCharges([]))
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => { load(); }, [load]);

  // 조건은 주소에 둔다: 신청을 처리하고 뒤로 와도 보던 가맹점 그대로다. 대기 목록은 한 번에 다 오므로 화면에서 거른다
  const [params, setParams] = useSearchParams();
  const q = params.get('q') || '';
  const countByStore = new Map();
  charges.forEach((c) => countByStore.set(c.storeName, (countByStore.get(c.storeName) || 0) + 1));
  const store = params.get('store') || '';
  // 고른 가맹점의 신청을 모두 처리했어도 고르기 칸에는 남겨 둔다
  if (store && !countByStore.has(store)) countByStore.set(store, 0);
  const storeOptions = [...countByStore].sort(([a], [b]) => a.localeCompare(b, 'ko')).map(([name, n]) => [name, `${name} (${n})`]);
  const shown = charges.filter((c) => (!store || c.storeName === store)
    && (!q || String(c.id) === q.replace('#', '') || [c.storeName, c.requestUserName].some((v) => v?.includes(q))));
  const total = shown.reduce((sum, c) => sum + Number(c.amount || 0), 0);
  const filtered = Boolean(store || q);
  const openDetail = (c) => navigate(`/admin/deposit/charges/${c.id}`);

  return (
    <div className="space-y-6">
      <DepositPageHeader title="충전 승인 대기"
        description="점주가 사유와 함께 보낸 충전 신청입니다. 줄을 누르면 상세 내용을 보고 승인(금액 조정 가능)하거나 반려할 수 있습니다.">
        <button type="button" onClick={load}
          className="self-start sm:self-auto px-4 py-2 text-sm rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">
          새로고침
        </button>
      </DepositPageHeader>

      <div className="grid grid-cols-2 gap-4 max-w-xl">
        <div className="rounded-[10px] bg-indigo-50 px-5 py-4">
          <p className="text-sm text-slate-600">{filtered ? '찾은 신청' : '대기 중인 신청'}</p>
          <p className="mt-1 text-2xl font-semibold text-indigo-700">{shown.length}건</p>
        </div>
        <div className="rounded-[10px] bg-slate-50 px-5 py-4">
          <p className="text-sm text-slate-600">신청 금액 합계</p>
          <p className="mt-1 text-2xl font-semibold text-slate-900 tabular-nums">{total.toLocaleString('ko-KR')}원</p>
        </div>
      </div>

      {charges.length > 0 && (
        <ListSearch value={{ store, q }} placeholder="신청번호, 가맹점, 신청자" total={shown.length}
          selects={[{ key: 'store', label: '가맹점', all: '모든 가맹점', options: storeOptions }]}
          onChange={(next) => setParams(Object.fromEntries(Object.entries(next).filter(([, v]) => v)))} />
      )}

      {loading ? (
        <div className="py-16 flex justify-center"><Spinner size="lg" /></div>
      ) : shown.length === 0 ? (
        <EmptyState message={filtered && charges.length > 0 ? '조건에 맞는 충전 신청이 없습니다.' : '대기 중인 충전 신청이 없습니다.'} />
      ) : (
        <div className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
          <div className="relative overflow-x-auto">
            <table className="min-w-full text-sm">
              <thead className="bg-indigo-50/60 text-xs text-slate-600">
                <tr>
                  <th className="px-4 py-3 text-left font-semibold">신청번호</th>
                  <th className="px-4 py-3 text-left font-semibold">가맹점</th>
                  <th className="px-4 py-3 text-left font-semibold">신청자</th>
                  <th className="px-4 py-3 text-left font-semibold">사유</th>
                  <th className="px-4 py-3 text-right font-semibold">금액</th>
                  <th className="px-4 py-3 text-right font-semibold">신청일</th>
                  <th className="px-4 py-3 text-right font-semibold"><span className="sr-only">상세</span></th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {shown.map((c) => (
                  <tr key={c.id} onClick={() => openDetail(c)} className="cursor-pointer hover:bg-indigo-50/40">
                    <td className="px-4 py-3 font-semibold text-slate-800 whitespace-nowrap">#{c.id}</td>
                    <td className="px-4 py-3 text-slate-800 whitespace-nowrap">{c.storeName || '-'}</td>
                    <td className="px-4 py-3 text-slate-600 whitespace-nowrap">{c.requestUserName || '-'}</td>
                    <td className="px-4 py-3 text-slate-700 min-w-[16rem] max-w-md">
                      {c.changeRequestId && (
                        <span className="inline-block mr-1.5 px-1.5 py-0.5 rounded-[10px] text-[11px] bg-indigo-100 text-indigo-700 align-middle">직원 요청</span>
                      )}
                      <span className="align-middle whitespace-pre-line break-keep">{c.reason || '-'}</span>
                    </td>
                    <td className="px-4 py-3 text-right font-semibold text-slate-900 tabular-nums whitespace-nowrap">
                      {Number(c.amount || 0).toLocaleString('ko-KR')}원
                    </td>
                    <td className="px-4 py-3 text-right text-xs text-slate-500 whitespace-nowrap">
                      {c.requestDate ? new Date(c.requestDate).toLocaleString('ko-KR') : '-'}
                    </td>
                    <td className="px-4 py-3 text-right">
                      <button type="button" onClick={(e) => { e.stopPropagation(); openDetail(c); }}
                        className="px-3 py-1.5 text-xs font-semibold rounded-full border border-indigo-300 text-indigo-700 hover:bg-indigo-50 whitespace-nowrap">
                        상세 보기 →
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

    </div>
  );
}
