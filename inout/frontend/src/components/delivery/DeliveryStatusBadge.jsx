import { DELIVERY_STATUS } from '../../utils/deliveryStatus';

export default function DeliveryStatusBadge({ status }) {
  const meta = DELIVERY_STATUS[status] || { label: status, dot: 'bg-slate-400', cls: 'bg-slate-100 text-slate-600 border-slate-200' };
  return (
    <span className={`inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-semibold border whitespace-nowrap ${meta.cls}`}>
      <span className={`w-1.5 h-1.5 rounded-full ${meta.dot}`} />
      {meta.label}
    </span>
  );
}
