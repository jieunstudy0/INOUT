import { Link } from 'react-router-dom';
import DashboardPanel from './DashboardPanel';

/** 재직일 칸. days는 입사일을 1일째로 센 값이고, 입사 전이면 0 이하 (입사 전날이 0) */
function tenure({ days, years, months }) {
  if (days < 1) return [`입사 ${1 - days}일 전`];
  const period = [years > 0 && `${years}년`, months > 0 && `${months}개월`].filter(Boolean).join(' ');
  return [`${days.toLocaleString('ko-KR')}일째`, period || '1개월 미만'];
}

/** 나의 근무 현황: 입사일 · 사용 가능 연차 · 재직일. summary는 직원 대시보드 응답 */
export default function WorkStatusTable({ summary }) {
  return (
    <DashboardPanel title="나의 근무 현황" part={summary} link={{ to: '/emp/leaves', label: '연차 신청' }}>
      {summary && <Table {...summary} />}
    </DashboardPanel>
  );
}

function Table({ employment, remainingLeaveDays, grantedLeaveDays }) {
  const [worked, period] = employment ? tenure(employment) : ['-'];
  const cells = [
    ['입사일', employment ? employment.hireDate.replaceAll('-', '.') : '-'],
    ['사용 가능 연차', `${remainingLeaveDays}일`, `${grantedLeaveDays}일 중 ${grantedLeaveDays - remainingLeaveDays}일 사용`],
    ['재직일', worked, period],
  ];
  return (
    <>
      <table className="w-full table-fixed text-center border border-slate-200">
        <thead>
          <tr className="bg-slate-50">
            {cells.map(([label]) => <th key={label} scope="col" className="px-1 py-2.5 text-xs sm:text-sm font-normal text-slate-600 border border-slate-200">{label}</th>)}
          </tr>
        </thead>
        <tbody>
          <tr>
            {cells.map(([label, value, sub]) => (
              <td key={label} className="px-1 py-4 align-top border border-slate-200">
                <span className="block text-sm sm:text-lg font-semibold text-slate-900">{value}</span>
                {sub && <span className="block mt-1 text-xs text-slate-500">{sub}</span>}
              </td>
            ))}
          </tr>
        </tbody>
      </table>
      {!employment && (
        <p className="mt-3 text-sm text-slate-500">
          입사일이 아직 등록되지 않았습니다. 점주에게 알려 주시면 직원 관리에서 등록할 수 있습니다. <Link to="/emp/requests?tab=owner" className="text-indigo-500 hover:underline">점주에게 요청</Link>
        </p>
      )}
    </>
  );
}
