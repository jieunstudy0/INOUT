import { useState } from 'react';

/** 개인정보 수집·이용 동의 (이메일 가입·소셜 가입 공통). 무엇을, 왜, 언제까지 쓰는지 펼쳐 볼 수 있다 */
export default function PrivacyConsent({ checked, onChange, error }) {
  const [open, setOpen] = useState(false);
  return (
    <div>
      <div className={`rounded-xl border ${error ? 'border-rose-300' : 'border-slate-200'} bg-slate-50`}>
        <div className="flex items-center justify-between gap-3 px-4 py-3">
          <label className="flex items-center gap-2 text-sm text-slate-700 cursor-pointer">
            <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} className="w-4 h-4 accent-indigo-600" />
            개인정보 수집·이용에 동의합니다 <span className="text-rose-500">*</span>
          </label>
          <button type="button" onClick={() => setOpen((v) => !v)} aria-expanded={open}
            className="shrink-0 text-xs font-semibold text-slate-500 underline underline-offset-4 hover:text-slate-700">
            {open ? '접기' : '내용 보기'}
          </button>
        </div>
        {open && (
          <dl className="px-4 pb-4 grid grid-cols-[72px_1fr] gap-x-3 gap-y-1.5 text-xs text-slate-600 leading-relaxed">
            <dt className="font-semibold text-slate-700">모으는 정보</dt><dd>이메일, 이름, 연락처, 생년월일, 근무할 매장, 입사일(직원)</dd>
            <dt className="font-semibold text-slate-700">쓰는 곳</dt><dd>본인 확인, 가입 승인과 소속 매장 지정, 재직 기간 표시, 업무 알림과 비밀번호 재설정 메일</dd>
            <dt className="font-semibold text-slate-700">보관 기간</dt><dd>가입 신청이 반려되면 바로 지우고, 승인되면 재직하는 동안 보관합니다. 퇴사하면 로그인할 수 없게 되고, 발주·재고 기록을 확인하기 위해 계정 정보는 남습니다.</dd>
            <dt className="font-semibold text-slate-700">거부할 때</dt><dd>동의하지 않을 수 있지만, 그 경우 가입할 수 없습니다.</dd>
          </dl>
        )}
      </div>
      {error && <p className="mt-1 ml-1 text-xs text-rose-600">{error}</p>}
    </div>
  );
}
