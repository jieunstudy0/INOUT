import { REQUEST_STATUS_META } from '../../utils/changeRequest';

/** 수정 요청 상태 (접수·처리 중·완료·반려·취소) */
export default function RequestStatusPill({ status }) {
  const meta = REQUEST_STATUS_META[status] || { label: status, cls: '' };
  return <span className={`shrink-0 whitespace-nowrap px-2 py-0.5 text-[11px] font-semibold rounded-full border ${meta.cls}`}>{meta.label}</span>;
}
