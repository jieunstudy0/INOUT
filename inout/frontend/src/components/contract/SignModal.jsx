import { useRef, useState } from 'react';
import { accountText, hoursText, periodText, wageText } from '../../utils/contract';
import ModalFrame, { ModalButtons, ModalSummary } from '../common/ModalFrame';

const W = 480;
const H = 170;
const MIN_LENGTH = 60;   // 점 하나만 찍은 것은 서명으로 보지 않는다

/** 손가락이나 마우스로 그리는 서명칸. onChange: 그린 그림(PNG data URL) 또는 '' */
function SignaturePad({ onChange }) {
  const canvas = useRef(null);
  const pen = useRef({ down: false, x: 0, y: 0, length: 0 });
  const [drawn, setDrawn] = useState(false);

  const point = (e) => {
    const box = canvas.current.getBoundingClientRect();
    return { x: ((e.clientX - box.left) / box.width) * W, y: ((e.clientY - box.top) / box.height) * H };
  };
  const start = (e) => {
    e.currentTarget.setPointerCapture?.(e.pointerId);
    Object.assign(pen.current, point(e), { down: true });
  };
  const move = (e) => {
    if (!pen.current.down) return;
    const p = point(e);
    const ctx = canvas.current.getContext('2d');
    Object.assign(ctx, { lineWidth: 3, lineCap: 'round', lineJoin: 'round', strokeStyle: '#0f172a' });
    ctx.beginPath();
    ctx.moveTo(pen.current.x, pen.current.y);
    ctx.lineTo(p.x, p.y);
    ctx.stroke();
    pen.current.length += Math.hypot(p.x - pen.current.x, p.y - pen.current.y);
    Object.assign(pen.current, p);
    if (!drawn) setDrawn(true);
  };
  const end = () => {
    if (!pen.current.down) return;
    pen.current.down = false;
    onChange(pen.current.length >= MIN_LENGTH ? canvas.current.toDataURL('image/png') : '');
  };
  const clear = () => {
    canvas.current.getContext('2d').clearRect(0, 0, W, H);
    pen.current.length = 0;
    setDrawn(false);
    onChange('');
  };

  return (
    <div>
      <div className="flex items-center justify-between">
        <p className="text-sm font-semibold text-slate-800">서명 <span className="text-rose-600">(필수)</span></p>
        <button type="button" onClick={clear} disabled={!drawn} className="text-sm text-slate-600 hover:text-slate-900 disabled:opacity-40">다시 그리기</button>
      </div>
      <div className="relative mt-1.5">
        <canvas ref={canvas} width={W} height={H} role="img" aria-label="서명칸. 손가락이나 마우스로 서명을 그려 주세요"
          onPointerDown={start} onPointerMove={move} onPointerUp={end} onPointerCancel={end}
          className="w-full rounded-xl border border-slate-300 bg-white touch-none cursor-crosshair" style={{ aspectRatio: `${W} / ${H}` }} />
        {!drawn && <p className="absolute inset-0 flex items-center justify-center text-sm text-slate-400 pointer-events-none">여기에 이름을 써서 서명해 주세요</p>}
      </div>
    </div>
  );
}

/** 서명 창: 중요한 조건을 다시 보여 주고 동의와 서명을 받는다. onSign(signature) */
export default function SignModal({ contract: c, role, busy, onClose, onSign }) {
  const [signature, setSignature] = useState('');
  const [read, setRead] = useState(false);
  const [share, setShare] = useState(false);
  const check = (checked, set, text) => (
    <label className="flex items-start gap-2.5 text-sm text-slate-800 cursor-pointer">
      <input type="checkbox" checked={checked} onChange={(e) => set(e.target.checked)} className="mt-0.5 w-4 h-4 shrink-0 accent-indigo-600" /><span>{text}</span>
    </label>
  );
  return (
    <ModalFrame title="근로계약서 서명" subtitle={`${c.storeName} · ${c.workerName}`} onClose={onClose} busy={busy}
      footer={<ModalButtons onCancel={onClose} onConfirm={() => onSign(signature)} busy={busy} disabled={!signature || !read || !share} confirmLabel={c.status === 'DRAFT' ? '서명하고 보내기' : '서명하기'} />}>
      <ModalSummary rows={[
        { label: '계약 기간', value: periodText(c.terms.startDate, c.terms.endDate) },
        { label: '한 주 근로시간', value: `${c.terms.shifts.length}일 · ${hoursText(c.weeklyMinutes)}` },
        { label: '임금', value: wageText(c.terms.wageType, c.terms.wage), strong: true },
        { label: '임금 계좌', value: accountText(c.terms.payAccount) },
      ]} />
      <div className="space-y-2.5">
        {check(read, setRead, '계약 내용을 모두 읽었고 이대로 계약하는 데 동의합니다.')}
        {check(share, setShare, role === 'emp'
          ? '인아웃 본사가 이 계약서(이름·생년월일·연락처·주소·임금·임금 계좌)를 조회하고, 서명 전에 고치거나 변경 계약을 제안할 수 있다는 것에 동의합니다.'
          : '인아웃 본사가 이 계약서를 조회하고, 서명 전에 고치거나 변경 계약을 제안할 수 있다는 것에 동의합니다.')}
      </div>
      <SignaturePad onChange={setSignature} />
    </ModalFrame>
  );
}
