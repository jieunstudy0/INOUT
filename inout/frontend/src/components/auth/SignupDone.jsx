import { useNavigate } from 'react-router-dom';

/** 가입 신청이 접수된 뒤 화면 (이메일·소셜 가입 공통) */
export default function SignupDone({ roleLabel, storeLabel }) {
  const navigate = useNavigate();
  return (
    <div className="text-center py-4 space-y-4">
      <div className="w-16 h-16 bg-indigo-100 text-indigo-700 rounded-full flex items-center justify-center mx-auto text-2xl">✓</div>
      <h2 className="text-lg font-bold text-slate-800">가입 신청이 접수되었습니다</h2>
      <dl className="text-sm text-left bg-slate-50 p-4 rounded-xl border border-slate-200 grid grid-cols-[88px_1fr] gap-y-1.5">
        <dt className="text-slate-500">신청 역할</dt><dd className="text-slate-800">{roleLabel}</dd>
        <dt className="text-slate-500">근무할 매장</dt><dd className="text-slate-800">{storeLabel}</dd>
      </dl>
      <p className="text-sm text-slate-600 leading-relaxed">
        본사에서 확인하고 <b>승인하면 로그인</b>할 수 있습니다.<br />승인 결과는 이메일로 알려 드립니다.
      </p>
      <button type="button" onClick={() => navigate('/login', { replace: true })}
        className="w-full bg-indigo-600 text-white py-3.5 rounded-xl font-bold hover:bg-indigo-700">
        로그인 화면으로
      </button>
    </div>
  );
}
