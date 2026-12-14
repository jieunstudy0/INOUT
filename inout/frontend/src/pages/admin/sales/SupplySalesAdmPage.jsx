import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { getSupplySales } from '../../../api/salesApi';
import Spinner from '../../../components/common/Spinner';
import PillTabs from '../../../components/common/PillTabs';
import DashboardPanel from '../../../components/dashboard/DashboardPanel';
import MonthChart from '../../../components/dashboard/MonthChart';
import { DepositPageHeader } from '../../../components/deposit/DepositShared';
import ItemSalesTable from '../../../components/sales/ItemSalesTable';
import ProfitPanel from '../../../components/sales/ProfitPanel';
import { monthRange, rangeLabel, signedWon } from '../../../utils/sales';

const PERIODS = [
  { key: 'this', label: '이번 달' },
  { key: 'last', label: '지난달' },
  { key: 'custom', label: '직접 고르기' },
];
const DATE_INPUT = 'h-11 px-3 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:border-indigo-600';

/** 고른 기간은 주소에 둔다: 매장의 발주 목록을 보고 뒤로 와도 그대로다 */
function usePeriod() {
  const [params, setParams] = useSearchParams();
  const key = PERIODS.some((p) => p.key === params.get('period')) ? params.get('period') : 'this';
  const preset = monthRange(key === 'last' ? -1 : 0);
  const from = key === 'custom' ? params.get('from') || preset.from : preset.from;
  const to = key === 'custom' ? params.get('to') || preset.to : preset.to;
  const pick = (next) => setParams(next === 'custom' ? { period: 'custom', from, to } : next === 'this' ? {} : { period: next }, { replace: true });
  const pickDates = (range) => setParams({ period: 'custom', from, to, ...range }, { replace: true });
  return { key, from, to, pick, pickDates };
}

/** 앞 기간과 견준 말. 앞 기간이 0원이거나 음수면 비율이 뜻이 없어 금액만 말한다 */
function comparison({ money, previous }) {
  const diff = money.net - previous.net;
  const label = rangeLabel(previous.from, previous.to);
  if (diff === 0) return `${label}과 같습니다`;
  const rate = previous.net > 0 ? ` (${Math.round((Math.abs(diff) / previous.net) * 100).toLocaleString('ko-KR')}%)` : '';
  return `${label}보다 ${signedWon(Math.abs(diff))}${rate} ${diff > 0 ? '많습니다' : '적습니다'}`;
}

function MoneyCards({ report }) {
  const { money } = report;
  return (
    <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
      <div className="rounded-[10px] px-5 py-4 bg-indigo-600 text-white">
        <p className="text-sm text-indigo-100">순매출 (결제 − 환불)</p>
        <p className="mt-1 text-2xl font-semibold tabular-nums">{signedWon(money.net)}</p>
        <p className="mt-1 text-xs text-indigo-100 break-keep">{comparison(report)}</p>
      </div>
      <div className="rounded-[10px] px-5 py-4 bg-indigo-50 text-indigo-700">
        <p className="text-sm text-slate-600">매장이 결제한 돈</p>
        <p className="mt-1 text-2xl font-semibold tabular-nums">{signedWon(money.paid)}</p>
      </div>
      <div className="rounded-[10px] px-5 py-4 bg-slate-50 text-slate-800">
        <p className="text-sm text-slate-600">매장에 돌려준 돈</p>
        <p className="mt-1 text-2xl font-semibold tabular-nums">{signedWon(-money.refunded)}</p>
        <p className="mt-1 text-xs text-slate-500 break-keep">반려·취소·배송 이상 환불. 지난달 발주라도 돌려준 날에 뺍니다</p>
      </div>
    </div>
  );
}

function StoreTable({ stores, total }) {
  if (stores.length === 0) return <p className="py-6 text-sm text-center text-slate-500">이 기간에 결제하거나 환불한 매장이 없습니다.</p>;
  return (
    <div className="overflow-x-auto">
      <table className="min-w-full text-sm">
        <thead className="text-xs text-slate-500">
          <tr>
            {['매장', '결제', '환불', '순매출', '비중'].map((h, i) => (
              <th key={h} className={`py-2 font-semibold whitespace-nowrap ${i === 0 ? 'text-left pr-3' : 'text-right pl-3'}`}>{h}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {stores.map((s) => (
            <tr key={s.storeId ?? 'none'} className="border-t border-slate-100">
              <td className="py-3 pr-3 whitespace-nowrap">
                {s.storeId == null ? <span className="text-slate-600">{s.storeName}</span> : (
                  <Link to={`/admin/orders?q=${encodeURIComponent(s.storeName)}`} aria-label={`${s.storeName} 발주 목록`}
                    className="font-semibold text-indigo-700 hover:underline underline-offset-4">{s.storeName}</Link>
                )}
              </td>
              <td className="py-3 pl-3 text-right tabular-nums whitespace-nowrap text-slate-600">{signedWon(s.money.paid)}</td>
              <td className="py-3 pl-3 text-right tabular-nums whitespace-nowrap text-slate-600">{signedWon(-s.money.refunded)}</td>
              <td className={`py-3 pl-3 text-right tabular-nums whitespace-nowrap font-semibold ${s.money.net < 0 ? 'text-rose-600' : 'text-slate-900'}`}>{signedWon(s.money.net)}</td>
              <td className="py-3 pl-3 text-right tabular-nums whitespace-nowrap text-slate-600">
                {/* 전체나 이 매장이 음수면 비중이 뜻을 잃는다 */}
                {total > 0 && s.money.net >= 0 ? `${Math.round((s.money.net / total) * 100)}%` : '-'}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** 본사 [매출 › 공급 매출] (/admin/sales) — 매장에 상품을 공급하고 받은 돈. 조회만 한다 */
export default function SupplySalesAdmPage() {
  const { key, from, to, pick, pickDates } = usePeriod();
  const [loaded, setLoaded] = useState(null);   // { query, report } — report가 null이면 불러오지 못한 것
  const query = `${from}~${to}`;
  const badRange = !from || !to || from > to;

  useEffect(() => {
    if (badRange) return undefined;
    let live = true;
    getSupplySales({ from, to })
      .then((report) => { if (live) setLoaded({ query, report }); })
      .catch(() => { if (live) setLoaded({ query, report: null }); });
    return () => { live = false; };
  }, [from, to, query, badRange]);

  const report = loaded?.query === query ? loaded.report : undefined;
  // 매장별 비중의 분모. 환불만 있는 매장(음수)이 있으면 순매출 합계로 나눌 때 100%를 넘는 매장이 생긴다
  const storeTotal = (report?.stores || []).reduce((sum, s) => sum + Math.max(s.money.net, 0), 0);

  return (
    <div className="space-y-5">
      <DepositPageHeader title="공급 매출" description="본사가 매장에 상품을 공급하고 받은 돈입니다. 예치금 충전은 매장이 맡긴 돈이라 매출에 넣지 않습니다." />

      <div className="flex flex-wrap items-center gap-3">
        <PillTabs tabs={PERIODS} value={key} onChange={pick} label="기간" />
        {key === 'custom' ? (
          <div className="flex flex-wrap items-center gap-2 text-sm text-slate-500">
            <input type="date" aria-label="시작일" value={from} max={to || undefined} onChange={(e) => e.target.value && pickDates({ from: e.target.value })} className={DATE_INPUT} />
            ~
            <input type="date" aria-label="종료일" value={to} min={from || undefined} onChange={(e) => e.target.value && pickDates({ to: e.target.value })} className={DATE_INPUT} />
          </div>
        ) : <span className="text-sm text-slate-500">{rangeLabel(from, to)}</span>}
      </div>

      {badRange && <p className="py-16 text-sm text-center text-slate-500">시작일이 종료일보다 늦습니다. 기간을 다시 골라 주세요.</p>}
      {!badRange && report === undefined && <div className="flex justify-center py-20"><Spinner size="lg" /></div>}
      {!badRange && report === null && <p className="py-16 text-sm text-center text-slate-500">공급 매출을 불러오지 못했습니다. 기간을 확인하거나 잠시 뒤 다시 열어 주세요.</p>}
      {!badRange && report && (
        <>
          <MoneyCards report={report} />
          <div className="grid grid-cols-1 xl:grid-cols-2 gap-4 items-start">
            <DashboardPanel title="월별 순매출" note="최근 6개월 · 만원"><MonthChart months={report.months} /></DashboardPanel>
            <DashboardPanel title="매장별" note="매장 이름을 누르면 그 매장의 발주가 나옵니다"><StoreTable stores={report.stores} total={storeTotal} /></DashboardPanel>
          </div>
          <ProfitPanel report={report} />
          <ItemSalesTable key={query} items={report.items} />
        </>
      )}
    </div>
  );
}
