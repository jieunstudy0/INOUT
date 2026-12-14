
/**
 * 예치금 화면 공용 부품 (본사 충전 승인·거래 이력·수동 지급, 점주·직원 예치금).
 * 색은 화면 톤에 맞춰 남색(indigo) 계열만 쓴다: 들어온 돈은 진한 남색, 나간 돈은 회색.
 */

/** 거래 구분 표시 */
export function TransactionTypeBadge({ type }) {
  const config = {
    CHARGE: { label: '충전', cls: 'bg-indigo-600 text-white' },
    REFUND: { label: '환불', cls: 'bg-indigo-100 text-indigo-700' },
    CARD_CANCEL: { label: '카드 취소', cls: 'bg-slate-100 text-slate-600 border border-slate-300' },
    CARD_CANCEL_REVERT: { label: '취소 되돌림', cls: 'bg-indigo-50 text-indigo-700 border border-indigo-200' },
    PAYMENT: { label: '결제', cls: 'bg-slate-100 text-slate-600' },
    USE: { label: '사용', cls: 'bg-slate-100 text-slate-600' },
  }[type] || { label: type, cls: 'bg-slate-100 text-slate-600' };
  return <span className={`px-2.5 py-1 rounded-full text-[11px] font-semibold ${config.cls}`}>{config.label}</span>;
}

/** 들어온 돈(+)인지 */
const isIncoming = (type) => type === 'CHARGE' || type === 'REFUND' || type === 'CARD_CANCEL_REVERT';

/** 금액 표시: 들어온 돈은 남색 +, 나간 돈은 회색 − */
export function SignedAmount({ type, amount }) {
  const plus = isIncoming(type);
  return (
    <span className={`font-semibold tabular-nums ${plus ? 'text-indigo-700' : 'text-slate-600'}`}>
      {plus ? '+' : '−'}{Number(amount || 0).toLocaleString('ko-KR')}원
    </span>
  );
}

/** 카드 충전 취소 요청 상태 (점주·본사 공용) */
export function CardCancelStatusBadge({ status }) {
  const config = {
    REQUESTED: { label: '본사 확인 중', cls: 'bg-indigo-50 text-indigo-700 border border-indigo-200' },
    CANCELLING: { label: '카드 취소 중', cls: 'bg-indigo-50 text-indigo-700 border border-indigo-200' },
    DONE: { label: '취소 완료', cls: 'bg-indigo-600 text-white' },
    REJECTED: { label: '반려', cls: 'bg-slate-100 text-slate-600 border border-slate-200' },
    FAILED: { label: '취소 실패', cls: 'bg-white text-slate-700 border border-slate-400' },
    WITHDRAWN: { label: '요청 거둠', cls: 'bg-slate-100 text-slate-500' },
  }[status] || { label: status, cls: 'bg-slate-100 text-slate-600' };
  return <span className={`px-2 py-0.5 rounded-full text-xs font-semibold whitespace-nowrap ${config.cls}`}>{config.label}</span>;
}

/** 충전 신청 상태 표시 (점주·본사 공용) */
export function ChargeStatusBadge({ status }) {
  const config = {
    PENDING: { label: '승인 대기', cls: 'bg-indigo-50 text-indigo-700 border border-indigo-200' },
    APPROVED: { label: '승인 완료', cls: 'bg-indigo-600 text-white' },
    REJECTED: { label: '반려', cls: 'bg-slate-100 text-slate-600 border border-slate-200' },
  }[status] || { label: status, cls: 'bg-slate-100 text-slate-600' };
  return <span className={`px-2 py-0.5 rounded-full text-xs font-semibold ${config.cls}`}>{config.label}</span>;
}

export function Pagination({ page, totalPages, onPageChange }) {
  if (totalPages <= 1) return null;
  const start = Math.max(0, page - 2);
  const end = Math.min(totalPages, start + 5);
  const pages = [];
  for (let i = start; i < end; i++) pages.push(i);
  const btn = 'w-8 h-8 flex items-center justify-center rounded-full text-sm transition-colors';
  return (
    <div className="flex items-center justify-center gap-1 mt-6">
      <button disabled={page === 0} onClick={() => onPageChange(page - 1)}
        className={`${btn} ${page === 0 ? 'text-slate-300 cursor-not-allowed' : 'text-slate-500 hover:bg-slate-100'}`}>&lt;</button>
      {pages.map((p) => (
        <button key={p} onClick={() => onPageChange(p)}
          className={`${btn} ${p === page ? 'bg-indigo-600 text-white' : 'text-slate-600 hover:bg-slate-100'}`}>{p + 1}</button>
      ))}
      <button disabled={page >= totalPages - 1} onClick={() => onPageChange(page + 1)}
        className={`${btn} ${page >= totalPages - 1 ? 'text-slate-300 cursor-not-allowed' : 'text-slate-500 hover:bg-slate-100'}`}>&gt;</button>
    </div>
  );
}

/** 본사 예치금 화면 머리말 */
export function DepositPageHeader({ title, description, children }) {
  return (
    <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-3">
      <div>
        <h2 className="text-2xl text-slate-900">{title}</h2>
        <p className="text-sm text-slate-500 mt-1">{description}</p>
      </div>
      {children}
    </div>
  );
}
