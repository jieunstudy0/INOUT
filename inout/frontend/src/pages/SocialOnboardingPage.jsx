import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { completeSocialOnboarding } from '../api/authApi';
import { toFieldErrors } from '../api/apiClient';
import { hireDateError } from '../utils/hireDate';
import { clearSession } from '../utils/session';
import HireDateField from '../components/auth/HireDateField';
import PrivacyConsent from '../components/auth/PrivacyConsent';
import SignupDone from '../components/auth/SignupDone';
import SignupStoreField, { UNDECIDED } from '../components/auth/SignupStoreField';

const ROLES = [
  {
    value: 'OWNER',
    label: '가맹점주',
    desc: '가맹점을 운영하며 발주 승인·직원 관리를 담당합니다.',
    icon: '🏪',
  },
  {
    value: 'EMPLOYEE',
    label: '직원',
    desc: '재고 확인, 발주 요청, 문의 등 현장 업무를 수행합니다.',
    icon: '👤',
  },
];

const FIELD_INPUT = 'w-full rounded-xl border border-slate-300 px-3 py-2.5 text-sm bg-white outline-none focus:border-indigo-500 focus:ring-2 focus:ring-indigo-100';
const FIELD_LABEL = 'block text-sm font-semibold text-slate-700 mb-1';

function parseTokenPayload(token) {
  try {
    if (!token) return {};
    return JSON.parse(atob(token.split('.')[1]));
  } catch {
    return {};
  }
}

export default function SocialOnboardingPage() {
  const [searchParams] = useSearchParams();

  const [accessToken] = useState(
    () => searchParams.get('accessToken') || localStorage.getItem('accessToken') || '',
  );
  const payload = parseTokenPayload(accessToken);

  const [name, setName] = useState(payload.name || '');
  const [selectedRole, setSelectedRole] = useState('');
  const [phone, setPhone] = useState('');
  const [birthday, setBirthday] = useState('');
  const [storeId, setStoreId] = useState('');
  const [hireDate, setHireDate] = useState('');
  const [storeLabel, setStoreLabel] = useState('');
  const [agreed, setAgreed] = useState(false);
  const [done, setDone] = useState(false);
  const [errors, setErrors] = useState({});
  const [submitting, setSubmitting] = useState(false);

  // 온보딩 진입 시 임시 토큰 저장 (API 호출에 사용)
  useEffect(() => {
    if (accessToken) localStorage.setItem('accessToken', accessToken);
  }, [accessToken]);

  const validate = () => {
    const errs = {};
    if (!name.trim()) {
      errs.name = '이름을 입력해 주세요.';
    } else if (name.trim().length < 2) {
      errs.name = '이름은 2자 이상 입력해 주세요.';
    } else if (name.trim().length > 50) {
      errs.name = '이름은 50자 이하로 입력해 주세요.';
    }
    if (!selectedRole) errs.role = '역할을 선택해 주세요.';
    if (!phone.trim()) {
      errs.phone = '연락처를 입력해 주세요.';
    } else if (!/^01[016789]-?\d{3,4}-?\d{4}$/.test(phone.trim())) {
      errs.phone = '올바른 휴대폰 번호 형식이 아닙니다. (예: 010-1234-5678)';
    }
    if (!birthday) {
      errs.birthday = '생년월일을 입력해 주세요.';
    } else {
      const d = new Date(birthday);
      const now = new Date();
      if (isNaN(d.getTime())) errs.birthday = '올바른 날짜를 입력해 주세요.';
      else if (d > now) errs.birthday = '생년월일은 오늘 이전이어야 합니다.';
    }
    if (!storeId) errs.storeId = '근무할 매장을 골라 주세요. 모르면 "아직 정해지지 않았어요"를 고르세요.';
    if (selectedRole === 'EMPLOYEE' && hireDateError(hireDate)) errs.hireDate = hireDateError(hireDate);
    if (!agreed) errs.privacyAgreed = '개인정보 수집·이용에 동의해 주세요.';
    return errs;
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    const errs = validate();
    if (Object.keys(errs).length > 0) {
      setErrors(errs);
      return;
    }
    setSubmitting(true);
    try {
      await completeSocialOnboarding({
        name: name.trim(), role: selectedRole, phone: phone.trim(), birthday,
        storeId: storeId === UNDECIDED ? null : Number(storeId),
        hireDate: selectedRole === 'EMPLOYEE' ? hireDate : null, privacyAgreed: agreed,
      });
      // 가입 정보를 넣는 동안만 쓰던 임시 로그인을 지운다. 승인된 뒤 다시 로그인한다
      clearSession();
      setDone(true);
    } catch (err) {
      // 실패 토스트는 인터셉터가 띄운다. 서버 검증 오류는 입력칸 아래에도 표시한다
      // (프론트 검증과 규칙이 어긋났을 때의 안전망)
      setErrors((prev) => ({ ...prev, ...toFieldErrors(err?.errors) }));
    } finally {
      setSubmitting(false);
    }
  };

  if (done) {
    return (
      <div className="min-h-screen bg-slate-50 flex items-center justify-center py-12 px-4">
        <div className="w-full max-w-lg bg-white rounded-3xl shadow-xl border border-slate-200 p-8 sm:p-10">
          <SignupDone roleLabel={ROLES.find((r) => r.value === selectedRole)?.label} storeLabel={storeLabel} />
        </div>
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-slate-50 flex items-center justify-center py-12 px-4">
      <div className="w-full max-w-lg bg-white rounded-3xl shadow-xl border border-slate-200 p-8 sm:p-10">

        {/* 헤더 */}
        <div className="flex flex-col items-center mb-8 text-center">
          <div className="w-12 h-12 bg-indigo-600 rounded-xl flex items-center justify-center mb-4 shadow-lg shadow-indigo-200">
            <span className="text-white text-xl">✦</span>
          </div>
          <h1 className="text-2xl font-bold text-slate-900">거의 다 왔어요!</h1>
          <p className="mt-1 text-sm text-slate-500">
            가입을 신청하면 본사가 확인합니다. 승인된 뒤에 로그인할 수 있습니다.
          </p>
        </div>

        <form onSubmit={handleSubmit} noValidate className="space-y-6">

          {/* 이메일 (Read-only) */}
          <div>
            <label className="block text-sm font-semibold text-slate-700 mb-1">이메일</label>
            <input
              readOnly
              value={payload.sub || ''}
              className="w-full rounded-xl border border-slate-200 bg-slate-50 px-3 py-2.5 text-sm text-slate-400 cursor-not-allowed"
            />
            <p className="mt-1 text-xs text-slate-400">구글 계정 이메일은 변경할 수 없습니다.</p>
          </div>

          {/* 이름 (편집 가능) */}
          <div>
            <label className="block text-sm font-semibold text-slate-700 mb-1">
              이름(실명) <span className="text-rose-500">*</span>
            </label>
            <input
              type="text"
              placeholder="실명을 입력해 주세요"
              value={name}
              onChange={(e) => { setName(e.target.value); setErrors((p) => ({ ...p, name: undefined })); }}
              className={[
                'w-full rounded-xl border px-3 py-2.5 text-sm outline-none transition',
                errors.name
                  ? 'border-rose-400 focus:ring-2 focus:ring-rose-200'
                  : 'border-slate-300 focus:border-indigo-500 focus:ring-2 focus:ring-indigo-100',
              ].join(' ')}
            />
            {errors.name
              ? <p className="mt-1 text-xs text-rose-500">{errors.name}</p>
              : <p className="mt-1 text-xs text-slate-400">구글 프로필 이름이 자동 입력되었습니다. 실명으로 수정해 주세요.</p>
            }
          </div>

          {/* 역할 선택 */}
          <div>
            <label className="block text-sm font-semibold text-slate-700 mb-2">
              신청할 역할 <span className="text-rose-500">*</span>
            </label>
            <div className="grid grid-cols-2 gap-3">
              {ROLES.map((r) => (
                <button
                  type="button"
                  key={r.value}
                  onClick={() => { setSelectedRole(r.value); setErrors((p) => ({ ...p, role: undefined })); }}
                  className={[
                    'flex flex-col items-center gap-1 rounded-2xl border-2 p-4 text-center transition-all',
                    selectedRole === r.value
                      ? 'border-indigo-500 bg-indigo-50 shadow-md shadow-indigo-100'
                      : 'border-slate-200 bg-white hover:border-slate-300',
                  ].join(' ')}
                >
                  <span className="text-2xl">{r.icon}</span>
                  <span className="text-sm font-bold text-slate-800">{r.label}</span>
                  <span className="text-xs text-slate-500 leading-snug">{r.desc}</span>
                </button>
              ))}
            </div>
            {errors.role && <p className="mt-1.5 text-xs text-rose-500">{errors.role}</p>}
          </div>

          {/* 연락처 */}
          <div>
            <label className="block text-sm font-semibold text-slate-700 mb-1">
              연락처 <span className="text-rose-500">*</span>
            </label>
            <input
              type="tel"
              placeholder="010-1234-5678"
              value={phone}
              onChange={(e) => { setPhone(e.target.value); setErrors((p) => ({ ...p, phone: undefined })); }}
              className={[
                'w-full rounded-xl border px-3 py-2.5 text-sm outline-none transition',
                errors.phone
                  ? 'border-rose-400 focus:ring-2 focus:ring-rose-200'
                  : 'border-slate-300 focus:border-indigo-500 focus:ring-2 focus:ring-indigo-100',
              ].join(' ')}
            />
            {errors.phone && <p className="mt-1 text-xs text-rose-500">{errors.phone}</p>}
          </div>

          {/* 생년월일 */}
          <div>
            <label className="block text-sm font-semibold text-slate-700 mb-1">
              생년월일 <span className="text-rose-500">*</span>
            </label>
            <input
              type="date"
              max={new Date().toISOString().split('T')[0]}
              value={birthday}
              onChange={(e) => { setBirthday(e.target.value); setErrors((p) => ({ ...p, birthday: undefined })); }}
              className={[
                'w-full rounded-xl border px-3 py-2.5 text-sm outline-none transition',
                errors.birthday
                  ? 'border-rose-400 focus:ring-2 focus:ring-rose-200'
                  : 'border-slate-300 focus:border-indigo-500 focus:ring-2 focus:ring-indigo-100',
              ].join(' ')}
            />
            {errors.birthday && <p className="mt-1 text-xs text-rose-500">{errors.birthday}</p>}
          </div>

          <SignupStoreField value={storeId} error={errors.storeId}
            onChange={(value, label) => { setStoreId(value); setStoreLabel(label); setErrors((p) => ({ ...p, storeId: undefined })); }}
            inputClass={FIELD_INPUT} labelClass={FIELD_LABEL} />

          {selectedRole === 'EMPLOYEE' && (
            <HireDateField value={hireDate} error={errors.hireDate} inputClass={FIELD_INPUT} labelClass={FIELD_LABEL}
              onChange={(value) => { setHireDate(value); setErrors((p) => ({ ...p, hireDate: undefined })); }} />
          )}

          <PrivacyConsent checked={agreed} onChange={(v) => { setAgreed(v); setErrors((p) => ({ ...p, privacyAgreed: undefined })); }} error={errors.privacyAgreed} />

          {/* 제출 */}
          <button
            type="submit"
            disabled={submitting}
            className="w-full rounded-xl bg-indigo-600 py-3 text-sm font-semibold text-white shadow-md shadow-indigo-200 hover:bg-indigo-700 transition disabled:opacity-60 disabled:cursor-not-allowed"
          >
            {submitting ? '보내는 중…' : '가입 신청'}
          </button>
        </form>
      </div>
    </div>
  );
}
