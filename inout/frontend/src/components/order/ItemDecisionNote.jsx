const DECISION = {
  APPROVED: { label: '승인', cls: 'text-emerald-700' },
  REJECTED: { label: '반려', cls: 'text-rose-700' },
  DELAYED: { label: '대기', cls: 'text-amber-800' },
};

/** 점주·직원 발주 상세에서 품목 이름 아래에 붙는 본사 처리 결과와 사유. 본사가 아직 정하지 않은 품목에는 나오지 않는다 */
export default function ItemDecisionNote({ status, reason }) {
  const decision = DECISION[status];
  if (!decision) return null;
  return (
    <p className={`mt-0.5 text-xs font-normal break-words ${decision.cls}`}>
      <b>본사 {decision.label}</b>{reason && ` · ${reason}`}
    </p>
  );
}
