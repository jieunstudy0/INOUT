/**
 * 화면 알림(토스트). 모양은 확인 창(ModalFrame)과 맞춘다 — 흰 카드, 둥근 모서리, 남색 제목, 오른쪽 위 X.
 * 화면을 막지 않고 오른쪽 위(휴대폰은 위쪽 가로 전체)에 떴다가 10초 뒤 사라진다.
 * 아래 얇은 막대가 남은 시간을 보여 주고, 마우스를 올리거나 손가락으로 누르고 있으면 멈춘다.
 */
const DURATION = 10_000;
const MAX_VISIBLE = 3; // 한꺼번에 너무 많이 쌓이지 않게, 넘치면 가장 오래된 것부터 닫는다

const typeConfig = {
  success: {
    title: '완료',
    tint: 'bg-emerald-50 text-emerald-600',
    bar: 'bg-emerald-500',
    path: 'M4.5 12.75l6 6 9-13.5',
  },
  error: {
    title: '오류',
    tint: 'bg-rose-50 text-rose-600',
    bar: 'bg-rose-500',
    path: 'M12 9v3.75m0 3.75h.008v.008H12v-.008z',
  },
  warning: {
    title: '확인해 주세요',
    tint: 'bg-amber-50 text-amber-600',
    bar: 'bg-amber-400',
    path: 'M12 9v3.75m0 3.75h.008v.008H12v-.008z',
  },
  info: {
    title: '안내',
    tint: 'bg-indigo-50 text-indigo-600',
    bar: 'bg-indigo-500',
    path: 'M11.25 11.25l.041-.02a.75.75 0 011.063.852l-.708 2.836a.75.75 0 001.063.853l.041-.021M12 8.25h.008v.008H12V8.25z',
  },
};

function getContainer() {
  return document.getElementById('toast-container');
}

function dismiss(el) {
  if (!el || el.dataset.leaving) return;
  el.dataset.leaving = '1';
  el._stopTimer?.();
  el.classList.remove('toast-enter');
  el.classList.add('toast-leave');
  setTimeout(() => {
    if (el.parentNode) el.parentNode.removeChild(el);
  }, 320);
}

/** action: { label, onClick } — 토스트 안에 다음 행동 버튼을 붙인다 (예: 충전하러 가기) */
function show(message, type = 'info', duration = DURATION, action) {
  const container = getContainer();
  if (!container) return;

  const cfg = typeConfig[type] || typeConfig.info;
  const ms = duration ?? DURATION;

  // 너무 많이 쌓이면 가장 오래된 것부터 닫는다
  const alive = [...container.children].filter((c) => !c.dataset.leaving);
  alive.slice(0, Math.max(0, alive.length - (MAX_VISIBLE - 1))).forEach(dismiss);

  const card = document.createElement('div');
  card.className = 'toast-enter pointer-events-auto relative overflow-hidden bg-white rounded-2xl shadow-2xl border border-slate-200';
  card.setAttribute('role', type === 'error' ? 'alert' : 'status');

  const body = document.createElement('div');
  body.className = 'flex items-start gap-3 pl-5 pr-12 pt-5 pb-5';

  const icon = document.createElement('div');
  icon.className = `shrink-0 w-9 h-9 rounded-full flex items-center justify-center ${cfg.tint}`;
  icon.innerHTML = `<svg class="w-5 h-5" fill="none" viewBox="0 0 24 24" stroke-width="2.2" stroke="currentColor" aria-hidden="true"><path stroke-linecap="round" stroke-linejoin="round" d="${cfg.path}"/></svg>`;

  const text = document.createElement('div');
  text.className = 'flex-1 min-w-0 pt-0.5';

  const titleEl = document.createElement('p');
  titleEl.className = 'text-lg font-normal text-indigo-950 leading-snug';
  titleEl.textContent = cfg.title;

  const msgEl = document.createElement('p');
  msgEl.className = 'mt-1 text-[15px] text-slate-700 leading-relaxed break-keep break-words whitespace-pre-line';
  msgEl.textContent = message;

  text.appendChild(titleEl);
  text.appendChild(msgEl);

  if (action?.label) {
    const actionBtn = document.createElement('button');
    actionBtn.type = 'button';
    actionBtn.className = 'mt-3 inline-flex items-center h-9 px-4 rounded-full border border-indigo-600 text-sm font-semibold text-indigo-600 hover:bg-indigo-50';
    actionBtn.textContent = action.label;
    actionBtn.onclick = () => {
      action.onClick?.();
      dismiss(card);
    };
    text.appendChild(actionBtn);
  }

  // 확인 창과 같은 오른쪽 위 X
  const closeBtn = document.createElement('button');
  closeBtn.type = 'button';
  closeBtn.setAttribute('aria-label', '알림 닫기');
  closeBtn.className = 'absolute top-4 right-4 p-1 text-indigo-600 hover:text-indigo-800';
  closeBtn.innerHTML = '<svg class="w-5 h-5" fill="none" viewBox="0 0 24 24" stroke-width="1.8" stroke="currentColor" aria-hidden="true"><path stroke-linecap="round" stroke-linejoin="round" d="M6 18L18 6M6 6l12 12"/></svg>';
  closeBtn.onclick = () => dismiss(card);

  // 남은 시간 막대 (아래쪽, 오른쪽에서 왼쪽으로 줄어든다)
  const track = document.createElement('div');
  track.className = 'absolute left-0 right-0 bottom-0 h-1 bg-slate-100';
  const bar = document.createElement('div');
  bar.className = `h-full ${cfg.bar}`;
  bar.style.transformOrigin = 'left';
  bar.style.animation = `toast-progress ${ms}ms linear forwards`;
  track.appendChild(bar);

  body.appendChild(icon);
  body.appendChild(text);
  card.appendChild(body);
  card.appendChild(closeBtn);
  card.appendChild(track);
  container.appendChild(card);

  // 남은 시간을 기억해, 마우스를 올리거나 누르고 있으면 멈췄다가 떼면 남은 만큼 이어 간다
  let remaining = ms;
  let startedAt = Date.now();
  let timer = setTimeout(() => dismiss(card), remaining);
  const pause = () => {
    clearTimeout(timer);
    remaining -= Date.now() - startedAt;
    bar.style.animationPlayState = 'paused';
  };
  const resume = () => {
    if (card.dataset.leaving) return;
    startedAt = Date.now();
    bar.style.animationPlayState = 'running';
    timer = setTimeout(() => dismiss(card), Math.max(remaining, 800));
  };
  card._stopTimer = () => clearTimeout(timer);
  card.addEventListener('mouseenter', pause);
  card.addEventListener('mouseleave', resume);
  card.addEventListener('touchstart', pause, { passive: true });
  card.addEventListener('touchend', resume);
}

export const Toast = {
  show,
  success: (msg, dur) => show(msg, 'success', dur),
  error:   (msg, dur, action) => show(msg, 'error', dur, action),
  warning: (msg, dur) => show(msg, 'warning', dur),
  info:    (msg, dur) => show(msg, 'info',    dur),
};
