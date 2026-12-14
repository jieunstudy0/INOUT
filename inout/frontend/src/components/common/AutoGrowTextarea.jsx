import { useLayoutEffect, useRef } from 'react';

/**
 * 글이 길어지면 아래로 늘어나는 입력칸 (댓글·답변용).
 * 한 줄짜리 input은 긴 글을 옆으로 밀어 앞부분이 안 보이므로, 줄바꿈되며 높이가 늘어나는 textarea를 쓴다.
 *
 * minRows: 처음 높이(줄 수), maxHeight: 이 높이(px)를 넘으면 더 늘지 않고 안에서 스크롤
 * submitOnCtrlEnter: Ctrl(⌘)+Enter로 감싼 form을 제출한다 (Enter만 누르면 줄바꿈)
 */
export default function AutoGrowTextarea({
  value, minRows = 1, maxHeight = 240, submitOnCtrlEnter = false, className = '', onKeyDown, ...rest
}) {
  const ref = useRef(null);

  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    el.style.height = 'auto';
    const next = Math.min(el.scrollHeight, maxHeight);
    el.style.height = `${next}px`;
    el.style.overflowY = el.scrollHeight > maxHeight ? 'auto' : 'hidden';
  }, [value, maxHeight]);

  const handleKeyDown = (e) => {
    if (submitOnCtrlEnter && e.key === 'Enter' && (e.ctrlKey || e.metaKey) && e.currentTarget.form) {
      e.preventDefault();
      e.currentTarget.form.requestSubmit();
    }
    onKeyDown?.(e);
  };

  return (
    <textarea ref={ref} rows={minRows} value={value} onKeyDown={handleKeyDown}
      className={`resize-none leading-relaxed ${className}`} {...rest} />
  );
}
