/** 문의 상태 (본사·점주·직원 공용). 열어 봤는지가 아니라 받은 쪽이 답변했는지로 정한다 */
export default function InquiryStatusBadge({ answered }) {
  return (
    <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold whitespace-nowrap ${
      answered ? 'bg-emerald-100 text-emerald-700' : 'bg-rose-100 text-rose-600'}`}>
      {answered ? '답변 완료' : '답변 대기'}
    </span>
  );
}
