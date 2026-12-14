import { useEffect, useRef, useState } from 'react';
import { subscribeDialog } from '../../utils/dialog';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from './ModalFrame';

/**
 * utils/dialog의 confirmDialog·promptDialog·alertDialog 창을 그린다. App에 한 번만 둔다.
 * 여러 요청이 겹치면 차례대로 하나씩 보여 준다.
 */
export default function DialogHost() {
  const [items, setItems] = useState([]);
  const current = items[0];

  useEffect(() => subscribeDialog((item) => setItems((list) => [...list, item])), []);

  const close = (value) => {
    current.resolve(value);
    setItems((list) => list.slice(1));
  };

  if (!current) return null;
  return <DialogBox key={items.length + current.message} item={current} onClose={close} />;
}

function DialogBox({ item, onClose }) {
  const [value, setValue] = useState(item.defaultValue ?? '');
  const inputRef = useRef(null);
  const okRef = useRef(null);
  const isPrompt = item.kind === 'prompt';
  const isAlert = item.kind === 'alert';
  const trimmed = value.trim();
  const blocked = isPrompt && item.required !== false && !trimmed;

  const cancel = () => onClose(isPrompt ? null : isAlert ? undefined : false);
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
