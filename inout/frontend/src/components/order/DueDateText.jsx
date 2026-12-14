import { daysLeft, formatDue } from '../../utils/dueDate';

/**
 * 배송 요청 기한 표시: "12월 5일 (토)까지 · 3일 남음". 이틀 이하로 남으면 주황, 지나면 빨강.
 * 목록(inList)에는 "배송 요청 기한"이라는 이름이 따로 없어 "12월 5일 (토)까지 배송 요청"으로 쓰고, 남은 날은 아랫줄에 둔다.
 * open이 false(이미 도착했거나 닫힌 발주)면 날짜만 보여 준다. 기한이 없으면 아무것도 그리지 않는다.
 */
export default function DueDateText({ date, open = true, inList = false }) {
  if (!date) return null;
  const left = daysLeft(date);
  const tone = !open ? 'text-slate-500' : left < 0 ? 'font-semibold text-rose-600' : left <= 2 ? 'font-semibold text-amber-700' : 'text-slate-600';
  const count = !open ? '' : left < 0 ? `${-left}일 지남` : left === 0 ? '오늘' : `${left}일 남음`;
  if (!inList) return <span className={tone}>{formatDue(date)}까지{count && ` · ${count}`}</span>;
  return (
    <span className={`${tone} block mt-1 text-xs whitespace-nowrap`}>
      {formatDue(date)}까지 배송 요청
      {count && <span className="block">{count}</span>}
    </span>
  );
}
