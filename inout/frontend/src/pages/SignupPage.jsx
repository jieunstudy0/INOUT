import { useState } from 'react';
import { Link } from 'react-router-dom';
import { registerUser } from '../api/authApi';
import { toFieldErrors } from '../api/apiClient';
import EmailVerifyField from '../components/auth/EmailVerifyField';
import HireDateField from '../components/auth/HireDateField';
import PrivacyConsent from '../components/auth/PrivacyConsent';
import SignupDone from '../components/auth/SignupDone';
import SignupStoreField, { UNDECIDED } from '../components/auth/SignupStoreField';
import { hireDateError } from '../utils/hireDate';
import { PASSWORD_HINT, passwordError } from '../utils/passwordRule';

const InputClass = 'w-full px-4 py-3 text-sm bg-slate-50 border border-slate-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:border-transparent transition-all';
const LabelClass = 'block text-xs font-semibold text-slate-600 mb-1 ml-1';
const ROLES = [
  ['EMPLOYEE', '직원', '매장에서 재고·발주 업무를 합니다'],
  ['OWNER', '가맹점주', '매장을 운영하고 발주를 승인합니다'],
];
const Required = () => <span className="text-rose-500">*</span>;
const Err = ({ msg }) => (msg ? <p role="alert" className="mt-1 ml-1 text-xs text-rose-600">{msg}</p> : null);

/**
 * 이메일 회원가입 (/signup).
 * 이메일을 인증하고, 신청할 역할과 근무할 매장을 고른다. 고른 값은 본사 [인사 → 가입 승인]에 미리 골라져 나오고,
 * 실제 역할·매장은 본사가 승인할 때 정해진다. 승인되어야 로그인할 수 있다.
 */
export default function SignupPage() {
  const [form, setForm] = useState({ email: '', name: '', password: '', confirmPassword: '', phone: '', birthday: '', role: '', storeId: '', hireDate: '' });
  const [emailToken, setEmailToken] = useState('');
  const [agreed, setAgreed] = useState(false);
  const [storeLabel, setStoreLabel] = useState('');
  const [errors, setErrors] = useState({});
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);
  const [done, setDone] = useState(false);

  const setField = (name, value) => {
    setForm((prev) => ({ ...prev, [name]: value }));
    setErrors((prev) => ({ ...prev, [name]: undefined }));
    setError('');
  };
  const onChange = (e) => setField(e.target.name, e.target.value);

  const validate = () => {
    const errs = {};
    if (!emailToken) errs.emailToken = '이메일 인증을 해 주세요.';
    if (!form.name.trim()) errs.name = '이름을 입력해 주세요.';
    if (!form.phone.trim()) errs.phone = '연락처를 입력해 주세요.';
    if (!form.birthday) errs.birthday = '생년월일을 입력해 주세요.';
    if (!form.role) errs.role = '역할을 골라 주세요.';
    if (!form.storeId) errs.storeId = '근무할 매장을 골라 주세요. 모르면 "아직 정해지지 않았어요"를 고르세요.';
    if (form.role === 'EMPLOYEE' && hireDateError(form.hireDate)) errs.hireDate = hireDateError(form.hireDate);
    if (passwordError(form.password)) errs.password = passwordError(form.password);
    if (!form.confirmPassword || form.password !== form.confirmPassword) errs.confirmPassword = '비밀번호 확인이 일치하지 않습니다.';
    if (!agreed) errs.privacyAgreed = '개인정보 수집·이용에 동의해 주세요.';
    return errs;
  };

  const submit = async (e) => {
    e.preventDefault();
    const errs = validate();
    setErrors(errs);
    if (Object.keys(errs).length > 0) return setError('표시된 항목을 확인해 주세요.');

    setLoading(true);
    setError('');
    try {
      await registerUser({
        email: form.email.trim(), emailToken, name: form.name.trim(), phone: form.phone.trim(), birthday: form.birthday,
        role: form.role, storeId: form.storeId === UNDECIDED ? null : Number(form.storeId),
        hireDate: form.role === 'EMPLOYEE' ? form.hireDate : null,
        password: form.password, confirmPassword: form.confirmPassword, privacyAgreed: agreed,
      });
      setDone(true);
    } catch (err) {
      setErrors(toFieldErrors(err?.errors));
      setError(err?.message || '가입 신청을 보내지 못했습니다.');
      if (err?.resultCode === 'EMAIL_NOT_VERIFIED') setEmailToken(''); // 30분이 지난 인증: 다시 받게 한다
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="min-h-screen bg-slate-50 flex items-center justify-center py-10 px-4">
      <div className="bg-white shadow-xl rounded-2xl w-full max-w-[480px] border border-slate-200 p-6 sm:p-10">
        {done ? (
          <SignupDone roleLabel={ROLES.find(([v]) => v === form.role)?.[1]} storeLabel={storeLabel} />
        ) : (
          <form onSubmit={submit} className="space-y-4" noValidate>
            <div>
              <h2 className="text-xl font-bold text-slate-800">이메일로 가입하기</h2>
              <p className="mt-1 text-xs text-slate-500 leading-relaxed">
                가입을 신청하면 본사가 역할과 매장을 확인합니다. 승인된 뒤에 로그인할 수 있습니다.
              </p>
            </div>

            <EmailVerifyField email={form.email} onEmail={(v) => setField('email', v)} token={emailToken}
              onVerified={(t) => { setEmailToken(t); setErrors((p) => ({ ...p, emailToken: undefined, email: undefined })); }}
              error={errors.email || errors.emailToken} inputClass={InputClass} labelClass={LabelClass} />

            <div>
              <label htmlFor="su-name" className={LabelClass}>이름 <Required /></label>
              <input id="su-name" name="name" value={form.name} onChange={onChange} autoComplete="name" className={InputClass} placeholder="홍길동" />
              <Err msg={errors.name} />
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="su-phone" className={LabelClass}>연락처 <Required /></label>
                <input id="su-phone" type="tel" name="phone" value={form.phone} onChange={onChange} autoComplete="tel" className={InputClass} placeholder="010-0000-0000" />
                <Err msg={errors.phone} />
              </div>
              <div>
                <label htmlFor="su-birth" className={LabelClass}>생년월일 <Required /></label>
                <input id="su-birth" type="date" name="birthday" value={form.birthday} onChange={onChange} className={InputClass} />
                <Err msg={errors.birthday} />
              </div>
            </div>

            <fieldset>
              <legend className={LabelClass}>신청할 역할 <Required /></legend>
              <div className="grid grid-cols-2 gap-3">
                {ROLES.map(([value, label, desc]) => (
                  <label key={value} className={`relative rounded-xl border px-4 py-3 cursor-pointer focus-within:ring-2 focus-within:ring-indigo-500 ${
                    form.role === value ? 'border-indigo-600 bg-indigo-50' : 'border-slate-200 bg-slate-50 hover:border-slate-300'}`}>
                    <input type="radio" name="role" value={value} checked={form.role === value} onChange={onChange} className="sr-only" />
                    <span className="block text-sm font-semibold text-slate-800">{label}</span>
                    <span className="block mt-0.5 text-xs text-slate-500 leading-snug">{desc}</span>
                  </label>
                ))}
              </div>
              <Err msg={errors.role} />
            </fieldset>

            <SignupStoreField value={form.storeId} error={errors.storeId} inputClass={InputClass} labelClass={LabelClass}
              onChange={(value, label) => { setField('storeId', value); setStoreLabel(label); }} />

            {form.role === 'EMPLOYEE' && (
              <HireDateField value={form.hireDate} error={errors.hireDate} inputClass={InputClass} labelClass={LabelClass}
                onChange={(value) => setField('hireDate', value)} />
            )}

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="su-pw" className={LabelClass}>비밀번호 <Required /></label>
                <input id="su-pw" type="password" name="password" value={form.password} onChange={onChange} autoComplete="new-password" className={InputClass} />
              </div>
              <div>
                <label htmlFor="su-pw2" className={LabelClass}>비밀번호 확인 <Required /></label>
                <input id="su-pw2" type="password" name="confirmPassword" value={form.confirmPassword} onChange={onChange} autoComplete="new-password" className={InputClass} />
              </div>
              <div className="sm:col-span-2 -mt-2">
                {errors.password || errors.confirmPassword
                  ? <Err msg={errors.password || errors.confirmPassword} />
                  : <p className="ml-1 text-xs text-slate-500">{PASSWORD_HINT}</p>}
              </div>
            </div>

            <PrivacyConsent checked={agreed} onChange={(v) => { setAgreed(v); setErrors((p) => ({ ...p, privacyAgreed: undefined })); }} error={errors.privacyAgreed} />

            {error && <p role="alert" className="text-xs text-rose-600 bg-rose-50 border border-rose-100 rounded-lg px-3 py-2">{error}</p>}

            <button type="submit" disabled={loading}
              className="w-full bg-indigo-600 text-white py-3.5 rounded-xl font-bold hover:bg-indigo-700 disabled:opacity-60">
              {loading ? '보내는 중...' : '가입 신청'}
            </button>
            <p className="text-center text-xs text-slate-500">
              이미 계정이 있나요? <Link to="/login" className="font-semibold text-indigo-700 underline underline-offset-4">로그인</Link>
            </p>
          </form>
        )}
      </div>
    </div>
  );
}
