import { useEffect, useRef, useState } from 'react';
import { useLocation } from 'react-router-dom';
import { subscribeDialog } from '../../utils/dialog';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from './ModalFrame';

/**
 * utils/dialog의 confirmDialog·promptDialog·alertDialog 창을 그린다. App에 한 번만 둔다.
 * 여러 요청이 겹치면 차례대로 하나씩 보여 준다.
 * 창을 연 채 다른 화면으로 옮기면(뒤로 가기 등) 취소로 닫는다. 남겨 두면 다른 화면에서 앞 화면의 처리를 실행할 수 있다.
 */
export default function DialogHost() {
  const [items, setItems] = useState([]);
  const current = items[0];
  const { pathname } = useLocation();
  const waiting = useRef([]);   // 아직 답하지 않은 창. 화면을 옮길 때 모두 취소로 끝낸다

  useEffect(() => subscribeDialog((item) => {
    waiting.current.push(item);
    setItems((list) => [...list, item]);
  }), []);

  useEffect(() => () => {
    waiting.current.forEach((item) => item.resolve(cancelValue(item)));
    waiting.current = [];
    setItems([]);
  }, [pathname]);

  const close = (value) => {
    current.resolve(value);
    waiting.current = waiting.current.filter((item) => item !== current);
    setItems((list) => list.slice(1));
  };

  if (!current) return null;
  return <DialogBox key={items.length + current.message} item={current} onClose={close} />;
}

/** 취소했을 때 돌려주는 값 (utils/dialog의 약속과 같다) */
function cancelValue(item) {
  if (item.kind === 'prompt') return null;
  return item.kind === 'alert' ? undefined : false;
}

function DialogBox({ item, onClose }) {
  const [value, setValue] = useState(item.defaultValue ?? '');
  const inputRef = useRef(null);
  const okRef = useRef(null);
  const isPrompt = item.kind === 'prompt';
  const isAlert = item.kind === 'alert';
  const trimmed = value.trim();
  const blocked = isPrompt && item.required !== false && !trimmed;

  const cancel = () => onClose(cancelValue(item));
  const ok = () => {
    if (blocked) return;
    onClose(isPrompt ? trimmed : isAlert ? undefined : true);
  };

  useEffect(() => {
    (isPrompt ? inputRef.current : okRef.current)?.focus();
  }, [isPrompt]);

  // 제목을 따로 주지 않으면 종류에 맞는 기본 제목을 쓴다 (참고 창처럼 큰 제목이 늘 있다)
  const title = item.title || (isAlert ? '안내' : isPrompt ? '입력' : '확인');

  return (
    <ModalFrame layer="confirm" title={title} subtitle={item.subtitle} onClose={cancel}
      footer={(
        <ModalButtons onCancel={isAlert ? null : cancel} onConfirm={ok} confirmRef={okRef}
          confirmLabel={item.confirmLabel || '확인'} cancelLabel={item.cancelLabel || '취소'}
          danger={item.danger} disabled={blocked} />
      )}>
      {item.message && <p className="whitespace-pre-line break-keep">{item.message}</p>}
      <ModalSummary rows={item.details} />
      <ModalNotes notes={item.notes} tone={item.notesTone} />
      {isPrompt && (
        <input ref={inputRef} value={value} placeholder={item.placeholder} maxLength={item.maxLength}
          onChange={(e) => setValue(e.target.value)}
          onKeyDown={(e) => { if (e.key === 'Enter') ok(); }}
          className="w-full px-4 py-3 text-sm border border-slate-300 rounded-xl focus:outline-none focus:border-indigo-600" />
      )}
    </ModalFrame>
  );
}
