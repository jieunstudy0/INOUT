import { useState } from 'react';

/** 세 역할 대시보드의 공통 틀: 제목 줄과 [새로고침], 그 아래는 각 화면이 채운다 */
export default function DashboardShell({ title, subtitle, onRefresh, children }) {
  const [refreshing, setRefreshing] = useState(false);

  const refresh = async () => {
    setRefreshing(true);
    await onRefresh();
    setRefreshing(false);
  };

  return (
    <div className="space-y-5 max-w-7xl mx-auto break-keep">
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <h2 className="text-xl sm:text-2xl font-bold text-slate-800">{title}</h2>
          <p className="mt-1 text-sm text-slate-500">{subtitle}</p>
        </div>
        <button type="button" onClick={refresh} disabled={refreshing}
          className="shrink-0 px-4 py-2 text-sm rounded-xl bg-white border border-slate-200 text-slate-600 hover:bg-slate-50 disabled:opacity-50">
          {refreshing ? '불러오는 중' : '새로고침'}
        </button>
      </div>
      {children}
    </div>
  );
}
