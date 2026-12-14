import { Link } from 'react-router-dom';
import DashboardPanel from '../dashboard/DashboardPanel';
import { marginText, signedWon } from '../../utils/sales';

function Figure({ label, value, strong, tone = 'text-slate-900' }) {
  return (
    <div>
      <dt className="text-sm text-slate-600">{label}</dt>
      <dd className={`mt-1 tabular-nums ${strong ? 'text-2xl font-semibold' : 'text-lg'} ${tone}`}>{value}</dd>
    </div>
  );
}

/** 내보낸 상품으로 얼마를 남겼는지. 원가를 모르는 상품은 0원으로 치지 않고 빼고 알린다 */
export default function ProfitPanel({ report }) {
  const { amount, unknownAmount, cost, profit } = report.goods;
  const known = amount - unknownAmount;
  return (
    <DashboardPanel title="이익" note="본사가 승인해 매장으로 내보낸 상품 기준">
      {cost == null ? (
        <p className="py-6 text-sm text-center text-slate-500 break-keep">
          {amount === 0 ? '이 기간에 내보낸 상품이 없습니다.' : '이 기간에 내보낸 상품의 원가가 기록되지 않아 이익을 낼 수 없습니다.'}
        </p>
      ) : (
        <dl className="grid grid-cols-2 md:grid-cols-4 gap-4 py-2 items-end">
          <Figure label="공급 금액" value={signedWon(known)} />
          <Figure label="원가" value={signedWon(-cost)} />
          <Figure label="이익" value={signedWon(profit)} strong tone={profit < 0 ? 'text-rose-600' : 'text-indigo-700'} />
          <Figure label="이익률" value={marginText(profit, known)} />
        </dl>
      )}
      {unknownAmount !== 0 && (
        <p className="mt-2 rounded-lg bg-amber-50 text-amber-900 px-3 py-2 text-sm break-keep">
          원가를 모르는 {signedWon(unknownAmount)}어치는 이익 계산에서 뺐습니다. <Link to="/admin/sales/costs" className="font-semibold underline underline-offset-4">원가 관리</Link>에 적으면 그 뒤에 내보내는 상품부터 이익이 나옵니다.
        </p>
      )}
      <p className="mt-2 text-xs text-slate-500 break-keep">
        배송비와 인건비는 빼지 않은 이익입니다. 결제했지만 아직 승인하지 않은 발주는 들어 있지 않아 위의 순매출과 금액이 다를 수 있고, 나중에 배송 이상으로 환불하면 내보낸 달의 이익이 줄어듭니다.
      </p>
    </DashboardPanel>
  );
}
