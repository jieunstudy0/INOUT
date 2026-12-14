/** 어시스턴트가 입력칸을 채워 연 화면에 보이는 안내. action: 이 화면에서 할 일 (예: '신청하세요') */
export default function PrefillNotice({ action, className = '' }) {
  return (
    <p role="status" className={`rounded-xl border border-indigo-200 bg-indigo-50 px-4 py-3 text-sm text-indigo-800 break-keep ${className}`}>
      AI 어시스턴트가 채운 내용입니다. 확인 후 {action}
    </p>
  );
}
