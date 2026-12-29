import { daysLeft, formatDue } from '../../utils/dueDate';

/**
 * 도착 예정일 표시: "12월 30일 (수) 도착 예정 · 내일". 날이 지났는데 아직 안 왔으면 빨강으로 "2일 늦음".
 * 표(inList)에서는 칸이 좁아 남은 날을 아랫줄에 둔다. 도착한 배송(open=false)은 날짜만 보여 준다. 예정일이 없으면 아무것도 그리지 않는다.
 */
export default function ExpectedDateText({ date, open = true, inList = false }) {
  if (!date) return null;
  const left = daysLeft(date);
  const late = open && left < 0;
  const tone = late ? 'font-semibold text-rose-600' : open ? 'font-semibold text-indigo-700' : 'text-slate-500';
  const count = !open ? '' : late ? `${-left}일 늦음` : left === 0 ? '오늘' : left === 1 ? '내일' : `${left}일 뒤`;
  if (inList) return <span className={tone}>{formatDue(date)}<br />도착 예정 · {count}</span>;
  return <span className={tone}>{formatDue(date)} 도착 예정{count && ` · ${count}`}</span>;
}
