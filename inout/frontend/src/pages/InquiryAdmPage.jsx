import { useNavigate } from 'react-router-dom';
import { getAdminWaitingInquiries, getAdminInquiriesFromOwners, getAdminInquiriesFromEmployees } from '../api/inquiryApi';
import useInquiryList from '../hooks/useInquiryList';
import ListSearch from '../components/common/ListSearch';
import Pagination from '../components/common/Pagination';
import InquiryStatusBadge from '../components/inquiry/InquiryStatusBadge';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import PersonName from '../components/common/PersonName';

const TABS = [
  { key: 'waiting', fetch: getAdminWaitingInquiries, label: '답변 대기', desc: '본사가 아직 답변하지 않은 문의 (점주·직원 모두). 오래 기다린 것부터' },
  { key: 'from-owners', fetch: getAdminInquiriesFromOwners,    label: '가맹점주 문의',  desc: '점주가 본사로 보낸 문의 목록' },
  { key: 'from-employees', fetch: getAdminInquiriesFromEmployees, label: '매장직원 문의', desc: '매장 직원이 본사로 보낸 문의 목록 (내부 점주 문의는 표시되지 않음)' },
];

export default function InquiryAdmPage() {
  const navigate = useNavigate();
  const { tab: currentTab, keyword, page, loading, go, inquiries, totalPages, total } = useInquiryList(TABS);

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      {/* 헤더 */}
      <div>
        <h2 className="text-xl font-bold text-slate-800">가맹점 문의 관리</h2>
        <p className="text-sm text-slate-500 mt-0.5">
          본사로 접수된 문의를 탭별로 확인합니다. 상세 페이지에서 AI 답변 초안을 생성할 수 있습니다.
        </p>
      </div>

      {/* 탭 */}
      <div className="flex gap-1 border-b border-slate-200">
        {TABS.map((tab) => (
          <button
            key={tab.key}
            onClick={() => go({ tab: tab.key })}
            className={`px-5 py-2.5 text-sm font-semibold rounded-t-lg border-b-2 transition-colors ${
              currentTab.key === tab.key
                ? 'border-indigo-600 text-indigo-700 bg-indigo-50'
                : 'border-transparent text-slate-500 hover:text-slate-700 hover:bg-slate-50'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      <p className="text-xs text-slate-400">{currentTab.desc}</p>

      <ListSearch value={{ q: keyword }} onChange={go} placeholder="문의 번호, 제목, 작성자, 매장" total={loading ? null : total} />

      {/* 목록 */}
      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden relative">
        {loading && (
          <div className="absolute inset-0 bg-white/60 z-10 flex items-center justify-center">
            <Spinner size="lg" />
          </div>
        )}
        <table className="min-w-full divide-y divide-slate-200">
          <thead className="bg-slate-50">
            <tr>
              {['번호', '상태', '제목', 'AI 분류', '매장', '작성자', '등록일'].map(h => (
                <th key={h} className="px-5 py-3 text-left text-[11px] font-semibold text-slate-500">{h}</th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100 bg-white">
            {inquiries.length === 0 && !loading && (
              <tr><td colSpan="7" className="py-10"><EmptyState message={keyword ? `'${keyword}'(으)로 찾은 문의가 없습니다.` : currentTab.key === 'waiting' ? '답변을 기다리는 문의가 없습니다.' : '등록된 문의 내역이 없습니다.'} /></td></tr>
            )}
            {inquiries.map((item, index) => {
              const validId = item.inquiryId || item.id;
              const rowKey = validId || `inquiry-${index}`;
              return (
                <tr
                  key={rowKey}
                  onClick={() => navigate(`/admin/inquiries/${validId}`)}
                  className="hover:bg-slate-50 cursor-pointer transition-colors"
                >
                  <td className="px-5 py-4 text-sm text-slate-400">{validId}</td>
                  <td className="px-5 py-4"><InquiryStatusBadge answered={item.answered} /></td>
                  <td className={`px-5 py-4 text-sm ${!item.answered ? 'font-bold text-slate-900' : 'font-medium text-slate-700'}`}>
                    {item.title}
                  </td>
                  <td className="px-5 py-4">
                    {item.aiCategory || item.hasAiDraft ? (
                      <div className="flex flex-col gap-1">
                        {item.aiCategory && (
                          <span className="inline-flex w-fit px-2 py-0.5 rounded-full text-[10px] font-bold bg-violet-100 text-violet-700">
                            {item.aiCategory}
                          </span>
                        )}
                        {item.hasAiDraft && (
                          <span className="inline-flex w-fit px-2 py-0.5 rounded-full text-[10px] font-bold bg-teal-100 text-teal-700">
                            AI 초안
                          </span>
                        )}
                      </div>
                    ) : (
                      <span className="text-xs text-slate-300">—</span>
                    )}
                  </td>
                  <td className="px-5 py-4 text-sm text-slate-600 whitespace-nowrap">{item.storeName}</td>
                  <td className="px-5 py-4 text-sm text-slate-600 whitespace-nowrap"><PersonName name={item.authorName} /></td>
                  <td className="px-5 py-4 text-sm text-slate-500">{new Date(item.createdAt).toLocaleDateString('ko-KR')}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      <Pagination page={page} totalPages={totalPages} onPageChange={(p) => go({ page: p })} />
    </div>
  );
}
