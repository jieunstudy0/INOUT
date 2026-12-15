import { Link } from 'react-router-dom';
import BackButton from '../common/BackButton';
import { SignedAmount, TransactionTypeBadge } from './DepositShared';

const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;
const dateTime = (v) => (v ? new Date(v).toLocaleString('ko-KR') : '-');
const personText = (p) => (p ? `${p.name} (${p.role})` : '-');

/** 이 돈이 생긴 곳 */
const SOURCE_LABEL = {
  CHARGE_REQUEST: '본사에 신청한 충전',
  CARD_CHARGE: '카드로 바로 충전',
  CARD_CANCEL: '카드 충전 취소',
  ORDER: '발주',
  DELIVERY_ISSUE: '배송 신고',
  MANUAL: '본사 직접 처리',
  UNKNOWN: '원래 건 정보 없음',
};

/**
 * 예치금 거래 한 건의 상세 (본사 거래 이력·점주 예치금 관리 공용).
 * - basePath: 같은 발주의 다른 거래를 열 때 쓰는 주소 앞부분 (예: /admin/deposit/history)
 * - backTo: 목록 주소
 */
export default function DepositHistoryDetail({ detail, basePath, backTo, showStore = false }) {
  const d = detail;
  return (
    <div className="space-y-6 max-w-5xl">
      <div className="flex items-start justify-between gap-3 flex-wrap">
        <div>
          <BackButton to={backTo} history label="거래 목록으로" />
          <h2 className="mt-2 text-2xl text-slate-900 flex items-center gap-2 flex-wrap">
            거래 #{d.id} <TransactionTypeBadge type={d.type} />
          </h2>
          <p className="mt-1 text-sm text-slate-500">
            {showStore && <>{d.storeName} · </>}{dateTime(d.createdAt)} · {SOURCE_LABEL[d.source] || '-'}
          </p>
        </div>
      </div>

      {/* 금액과 잔액 */}
      <section className="grid grid-cols-1 md:grid-cols-3 gap-4">
        <div className="rounded-2xl bg-indigo-600 text-white px-5 py-4">
          <p className="text-sm text-indigo-100">{d.incoming ? '들어온 돈' : '나간 돈'}</p>
          <p className="mt-1 text-3xl font-semibold tabular-nums">{d.incoming ? '+' : '−'}{won(d.amount)}</p>
        </div>
        <div className="md:col-span-2 rounded-2xl bg-indigo-50 px-5 py-4">
          <p className="text-sm text-slate-600">매장 예치금 잔액</p>
          {d.balanceAfter != null ? (
            <p className="mt-1 text-2xl font-semibold tabular-nums text-slate-900">
              <span className="text-slate-500">{won(d.balanceBefore)}</span>
              <span className="mx-2 text-slate-400" aria-hidden="true">→</span>
              <span className="text-indigo-700">{won(d.balanceAfter)}</span>
            </p>
          ) : (
            <p className="mt-1 text-sm text-slate-500">예전 거래라 거래 후 잔액이 남아 있지 않습니다.</p>
          )}
        </div>
      </section>

      {d.summary && (
        <p className="rounded-2xl border border-indigo-100 bg-white px-5 py-4 text-slate-800 break-keep">{d.summary}</p>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-5 gap-6">
        {/* 어떻게 이루어졌나 */}
        <section className="lg:col-span-2 bg-white rounded-2xl border border-slate-200 overflow-hidden">
          <h3 className="px-5 py-3 border-b border-slate-100 text-sm font-semibold text-slate-700">진행 순서</h3>
          <ol className="px-5 py-4 space-y-4">
            {(d.steps || []).map((s, i) => (
              <li key={i} className="relative pl-6">
                <span aria-hidden="true"
                  className={`absolute left-0 top-1 w-3 h-3 rounded-full ${s.current ? 'bg-indigo-600 ring-4 ring-indigo-100' : 'bg-slate-300'}`} />
                {i < d.steps.length - 1 && <span aria-hidden="true" className="absolute left-[5px] top-5 bottom-[-14px] w-0.5 bg-slate-200" />}
                <p className={`text-sm ${s.current ? 'font-semibold text-indigo-700' : 'text-slate-800'}`}>
                  {s.label}{s.current && <span className="sr-only"> (이 거래)</span>}
                </p>
                <p className="text-xs text-slate-500">{dateTime(s.at)}{s.actor && <> · {s.actor}</>}</p>
                {s.note && <p className="mt-0.5 text-xs text-slate-600 break-keep">{s.note}</p>}
              </li>
            ))}
          </ol>
        </section>

        <div className="lg:col-span-3 space-y-6">
          {/* 거래 자체 */}
          <InfoSection title="거래 내용" rows={[
            { label: '구분', value: d.typeLabel },
            showStore ? { label: '가맹점', value: d.storeName } : null,
            { label: '거래 시각', value: dateTime(d.createdAt) },
            { label: '요청한 사람', value: personText(d.requester) },
            { label: '처리한 사람', value: personText(d.processor) },
            { label: '거래 설명', value: d.description || '-' },
            d.adminMemo ? { label: '본사 메모', value: d.adminMemo } : null,
          ].filter(Boolean)} />

          {(d.sections || []).map((s) => <InfoSection key={s.title} title={s.title} rows={s.rows} />)}
        </div>
      </div>

      {d.order && (
        <section className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
          <div className="px-5 py-3 border-b border-slate-100 flex items-center justify-between gap-3">
            <h3 className="text-sm font-semibold text-slate-700">발주 #{d.order.id} 품목</h3>
            <Link to={d.order.link} className="text-xs text-indigo-700 hover:underline">발주 상세 보기</Link>
          </div>
          <div className="overflow-x-auto">
            <table className="min-w-full text-sm">
              <thead className="bg-indigo-50/60 text-xs text-slate-600">
                <tr>
                  <th className="px-4 py-2.5 text-left font-semibold">상품</th>
                  <th className="px-4 py-2.5 text-left font-semibold">상태</th>
                  <th className="px-4 py-2.5 text-right font-semibold">수량</th>
                  <th className="px-4 py-2.5 text-right font-semibold">발주 때 단가</th>
                  <th className="px-4 py-2.5 text-right font-semibold">금액</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {d.order.lines.map((l, i) => (
                  <tr key={i} className={l.focus ? 'bg-indigo-50/70' : ''}>
                    <td className="px-4 py-2.5 text-slate-800">
                      {l.itemName}
                      {l.focus && <span className="ml-1.5 px-1.5 py-0.5 rounded-full text-[11px] bg-indigo-600 text-white">이 거래</span>}
                    </td>
                    <td className="px-4 py-2.5 text-slate-600 whitespace-nowrap">
                      {l.statusLabel}
                      {l.refundedQuantity > 0 && <span className="block text-xs text-indigo-700">환불 {l.refundedQuantity}개</span>}
                    </td>
                    <td className="px-4 py-2.5 text-right tabular-nums">{l.quantity.toLocaleString('ko-KR')}</td>
                    <td className="px-4 py-2.5 text-right tabular-nums text-slate-600">{won(l.unitPrice)}</td>
                    <td className="px-4 py-2.5 text-right tabular-nums">{won(l.subtotal)}</td>
                  </tr>
                ))}
              </tbody>
              <tfoot>
                <tr className="border-t border-slate-200">
                  <td colSpan={4} className="px-4 py-2.5 text-right text-xs text-slate-500">발주 총액</td>
                  <td className="px-4 py-2.5 text-right font-semibold tabular-nums">{won(d.order.totalPrice)}</td>
                </tr>
              </tfoot>
            </table>
          </div>
        </section>
      )}

      {d.related?.length > 1 && (
        <section className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
          <h3 className="px-5 py-3 border-b border-slate-100 text-sm font-semibold text-slate-700">이 발주에서 오간 예치금</h3>
          <ul className="divide-y divide-slate-100 text-sm">
            {d.related.map((r) => {
              const body = (
                <>
                  <span className="text-xs text-slate-500 whitespace-nowrap w-40 shrink-0">{dateTime(r.createdAt)}</span>
                  <TransactionTypeBadge type={r.type} />
                  <span className="flex-1 min-w-0 truncate text-slate-700" title={r.description}>{r.description}</span>
                  <SignedAmount type={r.type} amount={r.amount} />
                </>
              );
              return (
                <li key={r.id}>
                  {r.current ? (
                    <div className="px-5 py-2.5 flex items-center gap-3 bg-indigo-50/70" aria-current="true">{body}</div>
                  ) : (
                    <Link to={`${basePath}/${r.id}`} className="px-5 py-2.5 flex items-center gap-3 hover:bg-indigo-50/40">{body}</Link>
                  )}
                </li>
              );
            })}
          </ul>
        </section>
      )}
    </div>
  );
}

function InfoSection({ title, rows }) {
  return (
    <section className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
      <h3 className="px-5 py-3 border-b border-slate-100 text-sm font-semibold text-slate-700">{title}</h3>
      <dl className="divide-y divide-slate-100 text-sm">
        {rows.map((r, i) => (
          <div key={`${r.label}-${i}`} className="px-5 py-2.5 grid grid-cols-[8rem_1fr] gap-3">
            <dt className="text-slate-500">{r.label}</dt>
            <dd className="text-slate-900 break-all whitespace-pre-line">
              {r.link ? <Link to={r.link} className="text-indigo-700 hover:underline">{r.value}</Link>
                : r.externalLink ? <a href={r.externalLink} target="_blank" rel="noopener noreferrer" className="text-indigo-700 hover:underline">{r.value}</a>
                  : r.value}
            </dd>
          </div>
        ))}
      </dl>
    </section>
  );
}
