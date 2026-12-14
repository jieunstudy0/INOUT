import { useLocation, useNavigate } from 'react-router-dom';

/**
 * 이전 페이지로 가는 둥근 ← 버튼. 직원·점주·본사 화면 모두 이 모양 하나를 쓴다
 * (기준: 직원 [연차 신청 상세]의 흰 동그라미 + 왼쪽 화살표).
 *
 * - to: 누르면 갈 곳 (목록 등). 지금까지 각 화면이 가던 곳을 그대로 넘긴다.
 * - history: true면 앱 안에서 들어온 경우 진짜 이전 화면(검색·필터 그대로)으로 가고,
 *   주소창으로 바로 들어온 경우에만 to로 간다.
 * - label: 글씨가 없으므로 화면 읽기 프로그램과 마우스 올림 안내에 쓰는 이름.
 */
export default function BackButton({ to, history = false, label = '이전 페이지로', className = '' }) {
  const navigate = useNavigate();
  const location = useLocation();

  const goBack = () => {
    if (history && location.key !== 'default') navigate(-1);
    else navigate(to);
  };

  return (
    <button type="button" onClick={goBack} aria-label={label} title={label}
      className={`shrink-0 inline-flex items-center justify-center p-2 bg-white rounded-full shadow-sm border border-slate-200 text-slate-400 hover:text-indigo-600 transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500/40 ${className}`}>
      <svg className="w-5 h-5" fill="none" viewBox="0 0 24 24" strokeWidth="2.5" stroke="currentColor" aria-hidden="true">
        <path strokeLinecap="round" strokeLinejoin="round" d="M10.5 19.5L3 12m0 0l7.5-7.5M3 12h18" />
      </svg>
    </button>
  );
}
