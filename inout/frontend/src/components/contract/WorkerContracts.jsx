import { useEffect, useState } from 'react';
import { getContracts } from '../../api/contractApi';
import ContractTable from './ContractTable';

/** 직원 상세 안의 근로계약서 목록 (본사·점주). 직원이 아직 보내지 않은 초안은 보이지 않는다 */
export default function WorkerContracts({ role, workerId, headingClass }) {
  const [rows, setRows] = useState(null);
  useEffect(() => {
    let cancelled = false;
    getContracts(role, { workerId, size: 50 }).then((d) => { if (!cancelled) setRows(d?.content || []); }).catch(() => { if (!cancelled) setRows([]); });
    return () => { cancelled = true; };
  }, [role, workerId]);

  return (
    <section className="space-y-3">
      <h3 className={headingClass}>근로계약서</h3>
      {rows === null ? <p className="text-sm text-slate-500">불러오는 중...</p>
        : rows.length === 0 ? <p className="rounded-[10px] bg-slate-50 px-5 py-4 text-sm text-slate-600">이 직원과 쓴 근로계약서가 없습니다.</p>
          : <ContractTable rows={rows} role={role} showStore={role === 'admin'} />}
    </section>
  );
}
