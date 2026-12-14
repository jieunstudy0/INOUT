import { useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';

const VISIBLE = 4;

/** 서버가 준 NavLink.icon → 그림 */
const ICONS = {
  stock: 'M21 7.5l-9-5.25L3 7.5m18 0l-9 5.25m9-5.25v9l-9 5.25M3 7.5l9 5.25M3 7.5v9l9 5.25m0-9v9',
  order: 'M9 12h6m-6 4h6M9 5.25H6.75A1.5 1.5 0 005.25 6.75v12a1.5 1.5 0 001.5 1.5h10.5a1.5 1.5 0 001.5-1.5v-12a1.5 1.5 0 00-1.5-1.5H15m-6 0A1.5 1.5 0 0110.5 3.75h3A1.5 1.5 0 0115 5.25m-6 0A1.5 1.5 0 0010.5 6.75h3A1.5 1.5 0 0015 5.25',
  delivery: 'M3 6.75h10.5v9H3v-9zm10.5 3h3.75L21 13.5v2.25h-7.5v-6zM7.5 18.75a1.5 1.5 0 100-3 1.5 1.5 0 000 3zm9 0a1.5 1.5 0 100-3 1.5 1.5 0 000 3z',
  leave: 'M6.75 3v2.25M17.25 3v2.25M3.75 9h16.5M5.25 5.25h13.5a1.5 1.5 0 011.5 1.5v12a1.5 1.5 0 01-1.5 1.5H5.25a1.5 1.5 0 01-1.5-1.5v-12a1.5 1.5 0 011.5-1.5z',
  deposit: 'M2.25 8.25h19.5M4.5 5.25h15a2.25 2.25 0 012.25 2.25v9a2.25 2.25 0 01-2.25 2.25h-15A2.25 2.25 0 012.25 16.5v-9A2.25 2.25 0 014.5 5.25zM6 14.25h4.5',
  inquiry: 'M4.5 5.25h15a1.5 1.5 0 011.5 1.5v9a1.5 1.5 0 01-1.5 1.5H12l-4.5 3v-3h-3a1.5 1.5 0 01-1.5-1.5v-9a1.5 1.5 0 011.5-1.5z',
  request: 'M16.5 4.5l3 3L8.25 18.75l-4.5 1.5 1.5-4.5L16.5 4.5zM14.25 6.75l3 3',
  user: 'M15.75 7.5a3.75 3.75 0 11-7.5 0 3.75 3.75 0 017.5 0zM4.5 20.25a7.5 7.5 0 0115 0',
  dashboard: 'M3.75 12L12 4.5l8.25 7.5M6 10.5v9h4.5V15h3v4.5H18v-9',
  notification: 'M14.25 18.75a2.25 2.25 0 01-4.5 0M18 9.75a6 6 0 10-12 0c0 4.5-1.5 6-1.5 6h15s-1.5-1.5-1.5-6z',
};

const Icon = ({ path, className }) => (
  <svg className={`shrink-0 ${className}`} fill="none" viewBox="0 0 24 24" strokeWidth="1.7" stroke="currentColor" aria-hidden="true">
    <path strokeLinecap="round" strokeLinejoin="round" d={path} />
  </svg>
);

/**
 * 답변 아래 화면 이동 버튼. 순서는 서버가 정해 준 그대로 그린다.
 * PRIMARY(초안 확인)는 한 줄 전체를 채운 버튼, SECONDARY(관련 화면)는 테두리 버튼.
 */
export default function AssistantActionButtons({ links, onNavigate }) {
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const [expanded, setExpanded] = useState(false);

  if (!links?.length) return null;
  const shown = expanded ? links : links.slice(0, VISIBLE);
  const hidden = links.length - shown.length;

  const go = (link) => {
    onNavigate(link);
    // 초안을 만든 화면을 이미 보고 있으면 새 초안이 아직 안 보인다. 새로 불러온다 (대화는 남는다)
    if (link.kind === 'PRIMARY' && pathname === link.path && !link.state) { navigate(0); return; }
    navigate(link.path, { state: { ...link.state, from: 'ai-assistant' } });
  };

  return (
    <div className="mt-2.5 grid grid-cols-1 md:grid-cols-2 gap-2">
      {shown.map((link) => {
        const primary = link.kind === 'PRIMARY';
        const here = !primary && pathname === link.path && !link.state; // 채울 내용이 있으면 같은 화면이어도 눌러야 한다
        const style = here ? 'border border-slate-200 bg-slate-50 text-slate-500'
          : primary ? 'bg-indigo-600 text-white hover:bg-indigo-700'
            : 'border border-slate-300 bg-white text-slate-900 hover:border-indigo-600 hover:bg-indigo-50';
        return (
          <button key={link.id} type="button" disabled={here} onClick={() => go(link)}
            className={`min-h-11 px-3 md:px-2.5 py-2 rounded-xl flex items-center gap-2 md:gap-1.5 text-left text-sm md:text-[13px] leading-snug break-keep ${primary ? 'md:col-span-2 font-semibold' : ''} ${style}`}>
            <Icon path={ICONS[link.icon] || ICONS.dashboard} className="w-[18px] h-[18px] md:w-4 md:h-4" />
            <span className="min-w-0 flex-1">
              {link.label}
              {here && <span className="block text-[11px]">지금 보고 있는 화면</span>}
            </span>
            {!here && <Icon path="M8.25 4.5l7.5 7.5-7.5 7.5" className="w-3 h-3 opacity-60" />}
          </button>
        );
      })}
      {hidden > 0 && (
        <button type="button" onClick={() => setExpanded(true)}
          className="md:col-span-2 min-h-11 text-[13px] text-indigo-600 hover:underline underline-offset-4">
          관련 화면 {hidden}개 더보기
        </button>
      )}
    </div>
  );
}
