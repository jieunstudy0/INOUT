import { Toast } from '../../utils/toast';

/** 임금 받을 계좌. 점주·본사가 이체할 때 보고 복사한다 */
export default function PayAccountCard({ account, className }) {
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(account.number);
      Toast.success('계좌번호를 복사했습니다.');
    } catch {
      Toast.warning('복사하지 못했습니다. 계좌번호를 직접 선택해 복사해 주세요.');
    }
  };
  return (
    <section className={className}>
      <h3 className="text-base font-bold text-slate-900">임금 받을 계좌</h3>
      {account?.number ? (
        <>
          <dl className="mt-4 space-y-2 text-sm">
            {[['은행명', account.bankName], ['예금주', account.holder], ['계좌번호', account.number]].map(([name, value]) => (
              <div key={name} className="flex justify-between gap-3"><dt className="shrink-0 text-slate-500">{name}</dt><dd className="min-w-0 text-right font-semibold text-slate-900 break-all">{value}</dd></div>
            ))}
          </dl>
          <button type="button" onClick={copy} className="mt-4 w-full py-2 text-sm font-semibold rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50">계좌번호 복사</button>
        </>
      ) : <p className="mt-3 text-sm text-slate-600 break-keep">적은 계좌가 없습니다. 직원이 [내 근무 › 근로계약서]에서 적을 수 있습니다.</p>}
    </section>
  );
}
