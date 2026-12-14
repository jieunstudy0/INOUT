import BackButton from '../common/BackButton';

const won = (v) => (v != null ? `${Number(v).toLocaleString('ko-KR')}원` : '-');

/**
 * 발주 상세의 공통 모양 (본사 발주 관리, 점주 발주 조회, 직원 발주 내역).
 * 위: 제목·상태·안내 띠 / 왼쪽: 발주 정보 표 / 오른쪽: 금액 요약과 할 수 있는 일(actions) / 아래: 신청 품목·배송 탭(children).
 * 처리 버튼은 이 안에 없다. 부르는 화면이 actions로 넣는다 → 직원 상세는 조회만.
 *
 * infoRows·summary: [{ label, value, cls? }]
 */
export default function OrderDetailLayout({
  backTo, badge, notice, noticeDanger = false, infoRows, orderId, storeName, amount, itemsTitle, summary, amountLabel, actions,
  tab, onTabChange, itemCount, children,
}) {
  return (
    <div className="space-y-8 max-w-6xl mx-auto">
      <div className="space-y-3">
        <BackButton to={backTo} history />
        <div className="flex items-end justify-between flex-wrap gap-3">
          <h2 className="text-3xl font-bold text-slate-900">발주 상세</h2>
          {badge}
        </div>
        {notice && <p className={`rounded-xl px-5 py-4 text-sm ${noticeDanger ? 'bg-rose-50 text-rose-700' : 'bg-slate-100 text-slate-600'}`}>{notice}</p>}
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_360px] gap-8 items-start">
        <section className="min-w-0">
          <h3 className="text-lg font-bold text-slate-900 mb-3">발주 정보</h3>
          <table className="w-full border-t-2 border-slate-800 text-sm">
            <tbody>
              {infoRows.filter(Boolean).map((row) => (
                <tr key={row.label} className="border-b border-slate-200">
                  <th scope="row" className="w-32 bg-slate-50 px-5 py-3.5 text-left font-medium text-slate-600 align-top">{row.label}</th>
                  <td className="px-5 py-3.5 text-slate-800 break-words">{row.value}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>

        <aside className="lg:sticky lg:top-24 space-y-4">
          <div>
            <p className="text-sm text-slate-500">발주 #{orderId}</p>
            <h3 className="text-xl font-bold text-indigo-600 mt-0.5">{storeName || '소속 없음'}</h3>
            <p className="text-2xl font-bold text-indigo-600 mt-1">{won(amount)}</p>
            <p className="text-sm text-slate-600 mt-1">{itemsTitle}</p>
          </div>
          <div className="rounded-2xl border border-slate-200 bg-white overflow-hidden">
            <dl className="px-5 py-4 space-y-3 text-sm">
              {summary.filter(Boolean).map((row) => (
                <div key={row.label} className="flex justify-between gap-3">
                  <dt className="shrink-0 font-semibold text-slate-800">{row.label}</dt>
                  <dd className={`text-right ${row.cls || 'text-slate-700'}`}>{row.value}</dd>
                </div>
              ))}
            </dl>
            <div className="flex items-center justify-between bg-slate-50 border-t border-slate-200 px-5 py-4">
              <span className="text-sm font-semibold text-slate-800">{amountLabel}</span>
              <span className="text-lg font-bold text-slate-900">{won(amount)}</span>
            </div>
          </div>
          {actions}
        </aside>
      </div>

      <div role="tablist" aria-label="발주 상세 내용" className="grid grid-cols-2 rounded-xl border border-slate-300 overflow-hidden">
        {[{ key: 'items', label: `신청 품목 (${itemCount})` }, { key: 'delivery', label: '배송 · 운송장' }].map((t) => (
          <button key={t.key} type="button" role="tab" aria-selected={tab === t.key} onClick={() => onTabChange(t.key)}
            className={`py-3.5 text-sm font-semibold transition-colors ${tab === t.key ? 'bg-indigo-600 text-white' : 'bg-white text-slate-700 hover:bg-slate-50'}`}>
            {t.label}
          </button>
        ))}
      </div>

      {children}
    </div>
  );
}
