import { BANKS, DAYS, accountText, dayLabel, hoursText, toggleDay, won, workMinutes } from '../../utils/contract';

const input = 'w-full h-11 px-3 text-sm text-slate-900 border border-slate-300 rounded-[10px] bg-white focus:outline-none focus:border-indigo-600';
const label = 'block text-sm font-semibold text-slate-800';

/** 번호가 붙은 한 묶음. problems: 서버가 알려 준 고칠 것 중 이 묶음의 입력칸(fields)에 해당하는 것 */
function Section({ no, title, hint, fields, problems, children }) {
  const mine = problems.filter((p) => fields.includes(p.field));
  return (
    <section className={`rounded-2xl border bg-white p-5 sm:p-6 ${mine.length ? 'border-rose-300' : 'border-slate-200'}`}>
      <h3 className="text-base font-bold text-slate-900"><span className="text-indigo-700">{no}.</span> {title}</h3>
      {hint && <p className="mt-1 text-sm text-slate-500">{hint}</p>}
      <div className="mt-4 space-y-4">{children}</div>
      {mine.length > 0 && <ul className="mt-4 space-y-1 text-sm text-rose-600">{mine.map((p) => <li key={p.message}>• {p.message}</li>)}</ul>}
    </section>
  );
}

/** 둘 중 하나를 고르는 버튼 줄 */
function Choice({ value, options, onChange, name }) {
  return (
    <div role="radiogroup" aria-label={name} className="flex gap-2">
      {options.map(([key, text]) => (
        <button key={key} type="button" role="radio" aria-checked={value === key} onClick={() => onChange(key)}
          className={`h-11 px-5 text-sm font-semibold rounded-[10px] border ${value === key ? 'border-indigo-600 bg-indigo-50 text-indigo-700' : 'border-slate-300 bg-white text-slate-600 hover:bg-slate-50'}`}>
          {text}
        </button>
      ))}
    </div>
  );
}

/** 근로계약서 입력. 고용노동부 표준근로계약서의 항목 순서를 따른다. value는 utils/contract의 toForm 모양. accountEditable: 임금 계좌는 직원만 적는다 */
export default function ContractForm({ value: f, onChange, problems = [], minimumWage, accountEditable }) {
  const set = (patch) => onChange({ ...f, ...patch });
  const text = (key) => ({ value: f[key], onChange: (e) => set({ [key]: e.target.value }), className: `${input} mt-1.5` });
  const money = (key) => ({ value: f[key] === '' ? '' : Number(f[key]).toLocaleString('ko-KR'), onChange: (e) => set({ [key]: e.target.value.replace(/\D/g, '').slice(0, 10) }), inputMode: 'numeric', className: `${input} mt-1.5 text-right` });
  const account = (key, clean = (v) => v) => ({ value: f.payAccount[key], onChange: (e) => set({ payAccount: { ...f.payAccount, [key]: clean(e.target.value) } }), className: `${input} mt-1.5` });
  const setShift = (day, patch) => set({ shifts: f.shifts.map((s) => (s.day === day ? { ...s, ...patch } : s)) });
  const weekly = f.shifts.reduce((sum, s) => sum + workMinutes(s), 0);

  return (
    <div className="space-y-4">
      <Section no={1} title="근로계약 기간" fields={['startDate', 'endDate']} problems={problems}>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          <label className={label}>시작하는 날<input type="date" {...text('startDate')} /></label>
          <label className={label}>끝나는 날 <span className="font-normal text-slate-500">(정하지 않으면 비워 두세요)</span><input type="date" min={f.startDate || undefined} {...text('endDate')} /></label>
        </div>
      </Section>

      <Section no={2} title="일하는 곳과 하는 일" fields={['workplace', 'duty', 'workerAddress']} problems={problems}>
        <label className={label}>근무장소<input maxLength={200} {...text('workplace')} /></label>
        <label className={label}>업무 내용<input maxLength={200} placeholder="예: 음료 제조, 매장 청소, 계산" {...text('duty')} /></label>
        <label className={label}>직원 주소 <span className="font-normal text-slate-500">(계약서에만 쓰입니다)</span><input maxLength={200} placeholder="예: 서울 마포구 월드컵로 1" autoComplete="street-address" {...text('workerAddress')} /></label>
      </Section>

      <Section no={3} title="일하는 날과 시간" hint="일하는 요일을 누르고 시간을 정해 주세요. 휴게시간은 4시간 일하면 30분, 8시간 일하면 1시간 이상이어야 합니다." fields={['shifts']} problems={problems}>
        <div className="flex flex-wrap gap-2" role="group" aria-label="일하는 요일">
          {DAYS.map((d) => {
            const on = f.shifts.some((s) => s.day === d.key);
            return (
              <button key={d.key} type="button" aria-pressed={on} aria-label={`${d.label}요일`} onClick={() => set({ shifts: toggleDay(f.shifts, d.key) })}
                className={`w-11 h-11 rounded-full border text-sm font-semibold ${on ? 'bg-indigo-600 border-indigo-600 text-white' : 'border-slate-300 bg-white text-slate-600 hover:bg-slate-50'}`}>{d.label}</button>
            );
          })}
        </div>
        {f.shifts.length > 0 && (
          <div className="rounded-xl border border-slate-200 divide-y divide-slate-100">
            {f.shifts.map((s) => {
              const name = `${dayLabel(s.day)}요일`;
              return (
                <div key={s.day} className="flex flex-wrap items-center gap-x-3 gap-y-2 px-4 py-3 text-sm">
                  <b className="w-6 text-slate-900">{dayLabel(s.day)}</b>
                  <input type="time" aria-label={`${name} 시작`} value={s.start} onChange={(e) => setShift(s.day, { start: e.target.value })} className="h-10 px-2 border border-slate-300 rounded-lg" />
                  <span aria-hidden="true">~</span>
                  <input type="time" aria-label={`${name} 끝`} value={s.end} onChange={(e) => setShift(s.day, { end: e.target.value })} className="h-10 px-2 border border-slate-300 rounded-lg" />
                  <label className="flex items-center gap-1.5 text-slate-600">휴게
                    <input inputMode="numeric" aria-label={`${name} 휴게시간(분)`} value={s.breakMinutes} onChange={(e) => setShift(s.day, { breakMinutes: e.target.value.replace(/\D/g, '').slice(0, 3) })}
                      className="w-14 h-10 px-2 text-right border border-slate-300 rounded-lg text-slate-900" />분
                  </label>
                  <span className="ml-auto text-slate-600">{hoursText(workMinutes(s))}{s.start && s.end && s.end <= s.start && <span className="ml-1 text-xs text-amber-700">다음 날까지</span>}</span>
                </div>
              );
            })}
            <p className="flex justify-between px-4 py-3 bg-slate-50 rounded-b-xl text-sm font-semibold text-slate-900"><span>한 주 근로시간</span><span>{hoursText(weekly)}</span></p>
          </div>
        )}
      </Section>

      <Section no={4} title="주휴일" hint="한 주 15시간 이상 일하면 정해야 합니다. 일하지 않는 날 중에서 고릅니다." fields={['weeklyHoliday']} problems={problems}>
        <select aria-label="주휴일" value={f.weeklyHoliday} onChange={(e) => set({ weeklyHoliday: e.target.value })} className={`${input} sm:w-60`}>
          <option value="">정하지 않음</option>
          {DAYS.filter((d) => !f.shifts.some((s) => s.day === d.key) || f.weeklyHoliday === d.key).map((d) => <option key={d.key} value={d.key}>매주 {d.label}요일</option>)}
        </select>
      </Section>

      <Section no={5} title="임금" fields={['wage', 'bonus', 'payDay', 'payAccount']} problems={problems}>
        <div className="grid grid-cols-1 sm:grid-cols-[auto_1fr] gap-4 items-end">
          <div><p className={`${label} mb-1.5`}>정하는 방법</p><Choice name="임금을 정하는 방법" value={f.wageType} options={[['HOURLY', '시급'], ['MONTHLY', '월급']]} onChange={(v) => set({ wageType: v })} /></div>
          <label className={label}>{f.wageType === 'MONTHLY' ? '월급' : '시급'} (원)<input {...money('wage')} /></label>
        </div>
        {minimumWage > 0 && <p className="text-sm text-slate-500">적용되는 최저임금은 시급 {won(minimumWage)}입니다.</p>}
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          <label className={label}>상여금 <span className="font-normal text-slate-500">(없으면 비워 두세요)</span><input {...money('bonus')} /></label>
          <label className={label}>기타 급여 <span className="font-normal text-slate-500">(없으면 비워 두세요)</span><input maxLength={200} placeholder="예: 식대 월 10만원" {...text('otherPay')} /></label>
          <label className={label}>임금을 주는 날
            <select value={f.payDay} onChange={(e) => set({ payDay: e.target.value })} className={`${input} mt-1.5`}>
              <option value="">골라 주세요</option>
              {Array.from({ length: 30 }, (_, i) => i + 1).map((n) => <option key={n} value={n}>매월 {n}일</option>)}
              <option value="31">매월 말일</option>
            </select>
          </label>
        </div>
        <div className="border-t border-slate-200 pt-5">
          <h4 className="text-sm font-bold text-slate-900">임금 받을 계좌</h4>
          {accountEditable ? (
            <>
              <p className="mt-1 text-sm text-slate-500">임금은 이 계좌로 입금됩니다. 본인 이름의 계좌를 적어 주세요.</p>
              <div className="mt-3 grid grid-cols-1 sm:grid-cols-2 gap-4">
                <label className={label}>은행명<input list="bank-names" maxLength={30} placeholder="고르거나 직접 입력" autoComplete="off" {...account('bankName')} /></label>
                <datalist id="bank-names">{BANKS.map((b) => <option key={b} value={b} />)}</datalist>
                <label className={label}>예금주<input maxLength={50} autoComplete="off" {...account('holder')} /></label>
                <label className={`${label} sm:col-span-2`}>계좌번호<input inputMode="numeric" maxLength={30} placeholder="숫자만 또는 -를 넣어 입력" autoComplete="off" {...account('number', (v) => v.replace(/[^0-9-]/g, ''))} /></label>
              </div>
            </>
          ) : (
            <div className="mt-2 rounded-xl bg-slate-50 px-4 py-3 text-sm">
              <p className="font-semibold text-slate-900">{accountText(f.payAccount)}</p>
              <p className="mt-1 text-slate-500">임금 계좌는 직원 본인만 적고 고칠 수 있습니다.</p>
            </div>
          )}
        </div>
      </Section>

      <Section no={6} title="사회보험" hint="가입하는 보험을 골라 주세요." fields={[]} problems={problems}>
        <div className="flex flex-wrap gap-x-6 gap-y-3">
          {[['employmentInsurance', '고용보험'], ['accidentInsurance', '산재보험'], ['nationalPension', '국민연금'], ['healthInsurance', '건강보험']].map(([key, name]) => (
            <label key={key} className="flex items-center gap-2 text-sm text-slate-800 cursor-pointer">
              <input type="checkbox" checked={f[key]} onChange={(e) => set({ [key]: e.target.checked })} className="w-4 h-4 accent-indigo-600" />{name}
            </label>
          ))}
        </div>
      </Section>

      <Section no={7} title="그 밖의 약속" hint="따로 정한 것이 있으면 적어 주세요. 없으면 비워 둡니다." fields={['extraTerms']} problems={problems}>
        <textarea rows={4} maxLength={1000} aria-label="그 밖의 약속" value={f.extraTerms} onChange={(e) => set({ extraTerms: e.target.value })}
          className="w-full px-3 py-2.5 text-sm text-slate-900 border border-slate-300 rounded-[10px] focus:outline-none focus:border-indigo-600" />
      </Section>
    </div>
  );
}
