import { DELIVERY_STATUS } from '../../utils/deliveryStatus';

const ICON = {
  // 상자
  READY: { cls: 'bg-amber-50 text-amber-700', d: 'M21 7.5l-9-5.25L3 7.5m18 0l-9 5.25m9-5.25v9l-9 5.25M3 7.5l9 5.25M3 7.5v9l9 5.25m0-9v9' },
  // 트럭
  SHIPPING: { cls: 'bg-blue-50 text-blue-700', d: 'M8.25 18.75a1.5 1.5 0 01-3 0m3 0a1.5 1.5 0 00-3 0m3 0h6m-9 0H3.375a1.125 1.125 0 01-1.125-1.125V6.75A1.5 1.5 0 013.75 5.25h9a1.5 1.5 0 011.5 1.5v12m4.5 0a1.5 1.5 0 01-3 0m3 0a1.5 1.5 0 00-3 0m3 0h1.125c.621 0 1.125-.504 1.125-1.125V14.25l-2.6-4.55a1.5 1.5 0 00-1.3-.75H14.25' },
  // 체크
  COMPLETED: { cls: 'bg-emerald-50 text-emerald-700', d: 'M9 12.75L11.25 15 15 9.75M21 12a9 9 0 11-18 0 9 9 0 0118 0z' },
};

/** 발주 목록에서 배송이 어디까지 왔는지 알리는 아이콘과 짧은 글. 배송이 아직 없으면 '-' */
export default function DeliveryStatusIcon({ status }) {
  const icon = ICON[status];
  if (!icon) return <span className="text-xs text-slate-400" aria-label="배송 전">-</span>;
  return (
    <span className="inline-flex flex-col items-center gap-1 whitespace-nowrap">
      <span className={`inline-flex w-8 h-8 items-center justify-center rounded-full ${icon.cls}`}>
        <svg className="w-[18px] h-[18px]" fill="none" viewBox="0 0 24 24" strokeWidth="1.6" stroke="currentColor" aria-hidden="true">
          <path strokeLinecap="round" strokeLinejoin="round" d={icon.d} />
        </svg>
      </span>
      <span className="text-[11px] leading-none text-slate-600">{DELIVERY_STATUS[status].label}</span>
    </span>
  );
}
