import { accountText, dayLabel, formatDay, hoursText, won, workMinutes } from '../../utils/contract';

const NONE = '없음';

function Row({ no, title, children }) {
  return (
    <tr className="border-b border-slate-300 align-top break-inside-avoid">
      <th scope="row" className="w-32 sm:w-36 py-3 pr-3 text-left font-semibold text-slate-900">{no}. {title}</th>
      <td className="py-3 text-slate-800 whitespace-pre-line break-words">{children}</td>
    </tr>
  );
}

function Party({ title, rows, sign }) {
  return (
    <div className="break-inside-avoid">
      <p className="font-bold text-slate-900">{title}</p>
      <dl className="mt-2 space-y-1">
        {rows.map(([name, value]) => <div key={name} className="flex gap-2"><dt className="w-14 shrink-0 text-slate-500">{name}</dt><dd className="text-slate-800 break-words min-w-0">{value || '-'}</dd></div>)}
      </dl>
      <div className="mt-3 border-t border-slate-300 pt-2">
        <p className="text-slate-500">서명</p>
        {sign ? (
          <>
            <img src={sign.image} alt={`${sign.name} 서명`} className="h-16 max-w-[190px] object-contain object-left" />
            <p className="text-xs text-slate-500">{new Date(sign.signedAt).toLocaleString('ko-KR')}</p>
          </>
        ) : <p className="h-16 pt-2 text-slate-400">아직 서명하지 않았습니다</p>}
      </div>
    </div>
  );
}

/** 읽고 인쇄하는 근로계약서. 화면과 인쇄가 같은 모양이다 */
export default function ContractDocument({ contract: c }) {
  const t = c.terms;
  const insurances = [['employmentInsurance', '고용보험'], ['accidentInsurance', '산재보험'], ['nationalPension', '국민연금'], ['healthInsurance', '건강보험']].filter(([k]) => t[k]).map(([, n]) => n);
  return (
    <article className="bg-white text-sm leading-relaxed">
      <h1 className="text-center text-2xl font-bold tracking-widest text-slate-900">근로계약서</h1>
      <p className="mt-5 text-slate-800"><b>{c.storeName}</b>(이하 “사업주”)와(과) <b>{c.workerName}</b>(이하 “근로자”)은(는) 다음과 같이 근로계약을 맺습니다.</p>
      <table className="mt-5 w-full border-t-2 border-slate-900">
        <tbody>
          <Row no={1} title="계약 기간">{t.startDate ? `${formatDay(t.startDate)}부터 ${t.endDate ? `${formatDay(t.endDate)}까지` : '(끝나는 날을 정하지 않음)'}` : '-'}</Row>
          <Row no={2} title="근무장소">{t.workplace || '-'}</Row>
          <Row no={3} title="업무 내용">{t.duty || '-'}</Row>
          <Row no={4} title="근로시간">
            {t.shifts.length === 0 ? '-' : (
              <>
                <table className="w-full max-w-md">
                  <thead><tr className="text-left text-slate-500"><th className="font-normal pr-3">요일</th><th className="font-normal pr-3">시간</th><th className="font-normal pr-3">휴게</th><th className="font-normal">근로</th></tr></thead>
                  <tbody>
                    {t.shifts.map((s) => (
                      <tr key={s.day}><td className="pr-3">{dayLabel(s.day)}</td><td className="pr-3">{s.start?.slice(0, 5)} ~ {s.end && s.start && s.end <= s.start ? '다음 날 ' : ''}{s.end?.slice(0, 5)}</td><td className="pr-3">{s.breakMinutes ?? 0}분</td><td>{hoursText(workMinutes(s))}</td></tr>
                    ))}
                  </tbody>
                </table>
                <p className="mt-1.5 font-semibold">한 주 {t.shifts.length}일, {hoursText(c.weeklyMinutes)}</p>
              </>
            )}
          </Row>
          <Row no={5} title="주휴일">{t.weeklyHoliday ? `매주 ${dayLabel(t.weeklyHoliday)}요일 (약속한 근로일에 모두 일하면 유급)` : '없음 (한 주 15시간 미만)'}</Row>
          <Row no={6} title="임금">
            {`${t.wageType === 'MONTHLY' ? '월급' : '시급'} ${t.wage ? won(t.wage) : '-'}\n상여금: ${t.bonus ? won(t.bonus) : NONE}\n기타 급여: ${t.otherPay || NONE}\n주는 날: ${t.payDay ? (t.payDay === 31 ? '매월 말일' : `매월 ${t.payDay}일`) : '-'} (쉬는 날이면 그 전날)\n주는 방법: 근로자 이름의 계좌로 입금\n임금 계좌: ${accountText(t.payAccount)}`}
          </Row>
          <Row no={7} title="연차유급휴가">근로기준법이 정하는 바에 따라 줍니다.</Row>
          <Row no={8} title="사회보험">{insurances.length ? insurances.join(', ') : NONE}</Row>
          <Row no={9} title="계약서 교부">두 사람이 서명하면 이 계약서를 근로자에게 준 것으로 하며, 근로자는 언제든 INOUT에서 다시 보고 인쇄할 수 있습니다.</Row>
          <Row no={10} title="성실한 이행">사업주와 근로자는 이 계약서와 취업규칙을 지키고 성실하게 이행합니다.</Row>
          {t.extraTerms && <Row no={11} title="그 밖의 약속">{t.extraTerms}</Row>}
        </tbody>
      </table>
      <p className="mt-4 text-slate-600">이 계약서에 정하지 않은 것은 근로기준법에 따릅니다.</p>
      {c.completedAt && <p className="mt-6 text-center text-base text-slate-900">{new Date(c.completedAt).toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric' })}</p>}
      <div className="mt-6 grid grid-cols-1 sm:grid-cols-2 print:grid-cols-2 gap-8">
        <Party title="사업주" sign={c.ownerSign} rows={[['매장', c.storeName], ['대표자', c.ownerSign?.name], ['연락처', c.storePhone], ['주소', c.storeAddress]]} />
        <Party title="근로자" sign={c.workerSign} rows={[['이름', c.workerName], ['생년월일', c.workerBirthday && formatDay(c.workerBirthday)], ['연락처', c.workerPhone], ['주소', t.workerAddress]]} />
      </div>
    </article>
  );
}
