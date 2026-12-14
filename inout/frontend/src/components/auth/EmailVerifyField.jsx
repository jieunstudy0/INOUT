import { useEffect, useState } from 'react';
import { sendEmailCode, verifyEmailCode } from '../../api/authApi';

const RESEND_SECONDS = 60; // 서버 EmailVerification.RESEND_WAIT와 같은 값 (넘겨도 서버가 다시 막는다)
const CODE_SECONDS = 600;
const mmss = (sec) => `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')}`;

/**
 * 가입 이메일 + 인증번호. 확인이 끝나면 onVerified(토큰)을 부른다. 이메일을 바꾸면 처음부터 다시 인증한다.
 */
export default function EmailVerifyField({ email, onEmail, token, onVerified, error, inputClass, labelClass }) {
  const [sentAt, setSentAt] = useState(null);
  const [now, setNow] = useState(() => Date.now());
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState('');
  const [message, setMessage] = useState('');

  const waiting = sentAt != null && !token;
  useEffect(() => {
    if (!waiting) return undefined;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [waiting]);

  const passed = sentAt == null ? 0 : Math.max(0, Math.floor((now - sentAt) / 1000));
  const resendIn = sentAt == null ? 0 : Math.max(0, RESEND_SECONDS - passed);
  const codeLeft = Math.max(0, CODE_SECONDS - passed);

  const changeEmail = (value) => {
    onEmail(value);
    onVerified('');
    setSentAt(null);
    setCode('');
    setMessage('');
  };

  const send = async () => {
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) return setMessage('이메일 형식을 확인해 주세요.');
    setBusy('send');
    setMessage('');
    try {
      await sendEmailCode(email.trim());
      setSentAt(Date.now());
      setNow(Date.now());
      setCode('');
    } catch (err) {
      setMessage(err?.errors?.[0]?.message || err?.message || '인증번호를 보내지 못했습니다.');
    } finally {
      setBusy('');
    }
  };

  const verify = async () => {
    if (!/^\d{6}$/.test(code)) return setMessage('인증번호 6자리를 입력해 주세요.');
    setBusy('verify');
    setMessage('');
    try {
      const result = await verifyEmailCode(email.trim(), code);
      onVerified(result.emailToken);
      setSentAt(null);
    } catch (err) {
      setMessage(err?.message || '인증번호를 확인하지 못했습니다.');
    } finally {
      setBusy('');
    }
  };

  return (
    <div>
      <label htmlFor="su-email" className={labelClass}>이메일 <span className="text-rose-500">*</span></label>
      <div className="flex gap-2">
        <input id="su-email" type="email" value={email} onChange={(e) => changeEmail(e.target.value)} autoComplete="email"
          readOnly={!!token || !!busy} className={`${inputClass} min-w-0 flex-1 read-only:text-slate-500`} placeholder="name@company.com" />
        {token ? (
          <button type="button" onClick={() => changeEmail('')}
            className="shrink-0 w-28 text-xs font-semibold rounded-xl border border-slate-300 text-slate-700 hover:bg-slate-50">이메일 변경</button>
        ) : (
          <button type="button" onClick={send} disabled={!!busy || resendIn > 0}
            className="shrink-0 w-28 text-xs font-semibold rounded-xl border border-indigo-600 text-indigo-700 hover:bg-indigo-50 disabled:border-slate-300 disabled:text-slate-400 disabled:hover:bg-white">
            {busy === 'send' ? '보내는 중…' : resendIn > 0 ? `다시 받기 ${resendIn}초` : sentAt ? '다시 받기' : '인증번호 받기'}
          </button>
        )}
      </div>

      {waiting && (
        <div className="mt-2">
          <div className="flex gap-2">
            <div className="relative min-w-0 flex-1">
              <input aria-label="이메일 인증번호" inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={code}
                onChange={(e) => { setCode(e.target.value.replace(/\D/g, '')); setMessage(''); }}
                onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); verify(); } }}
                className={`${inputClass} pr-16 tracking-widest`} placeholder="6자리 숫자" />
              <span className={`absolute right-4 top-1/2 -translate-y-1/2 text-xs tabular-nums ${codeLeft === 0 ? 'text-rose-600' : 'text-slate-500'}`}>{mmss(codeLeft)}</span>
            </div>
            <button type="button" onClick={verify} disabled={!!busy || code.length !== 6}
              className="shrink-0 w-28 text-xs font-semibold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-40">
              {busy === 'verify' ? '확인 중…' : '확인'}
            </button>
          </div>
          {!message && <p className="mt-1 ml-1 text-xs text-slate-500">메일로 보낸 인증번호를 입력해 주세요. 오지 않으면 스팸함을 확인해 주세요.</p>}
        </div>
      )}
      {token && <p role="status" className="mt-1 ml-1 text-xs font-semibold text-emerald-700">✓ 이메일 인증이 끝났습니다.</p>}
      {(message || error) && <p role="alert" className="mt-1 ml-1 text-xs text-rose-600">{message || error}</p>}
    </div>
  );
}
