import { useState, useRef } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { createInquiry } from '../api/inquiryApi';
import { Toast } from '../utils/toast';
import Spinner from '../components/common/Spinner';
import { getPrimaryRole } from '../utils/roleUtils';
import BackButton from '../components/common/BackButton';
import PrefillNotice from '../components/assistant/PrefillNotice';

function getCurrentRole() {
  try {
    const token = localStorage.getItem('accessToken');
    if (token) {
      const payload = JSON.parse(atob(token.split('.')[1]));
      const roles = payload.roles || payload.auth || '';
      return getPrimaryRole(roles);
    }
  } catch {
    /* ignore */
  }
  return 'EMPLOYEE';
}

/** AI 어시스턴트가 채운 값(state.prefill)이 있으면 그 값으로 시작한다. 이 화면에서 다시 채워 달라고 해도 새 값으로 바뀌게 key를 준다 */
export default function InquiryCreatePage() {
  const { key, state } = useLocation();
  return <InquiryForm key={state?.prefill ? key : 'empty'} prefill={state?.prefill} />;
}

function InquiryForm({ prefill }) {
  const navigate = useNavigate();
  const role = getCurrentRole();
  const isOwner = role === 'OWNER';

  const [title, setTitle] = useState(prefill?.title || '');
  const [content, setContent] = useState(prefill?.content || '');
  const [targetType, setTargetType] = useState(prefill?.targetType || 'ADMIN');
  const [file, setFile] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const fileInputRef = useRef(null);

  const backPath = isOwner ? '/owner/inquiries' : '/emp/inquiries';

  const handleFileChange = (e) => {
    if (e.target.files && e.target.files[0]) setFile(e.target.files[0]);
  };

  const handleRemoveFile = () => {
    setFile(null);
    if (fileInputRef.current) fileInputRef.current.value = '';
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!title.trim() || !content.trim()) {
      return Toast.warning('제목과 내용을 모두 입력해주세요.');
    }

    setSubmitting(true);
    try {
      const formData = new FormData();
      formData.append('title', title.trim());
      formData.append('content', content.trim());
      formData.append('targetType', targetType);
      if (file) formData.append('file', file);

      await createInquiry(formData);
      Toast.success('문의가 등록되었습니다.');
      navigate(backPath, { replace: true });
    } catch {
      /* handled by interceptor */
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="max-w-4xl mx-auto space-y-6">
      {/* 헤더 */}
      <div>
        <BackButton to={backPath} history className="mb-3" />
        <h2 className="text-2xl font-bold text-slate-800">1:1 문의 작성</h2>
        <p className="text-sm text-slate-500 mt-1">문의 내용을 상세히 적어주세요. 필요시 파일을 첨부할 수 있습니다.</p>
      </div>

      {prefill && <PrefillNotice action="등록하세요." />}

      {/* AI 안내 배너 (본사 문의인 경우에만) */}
      {targetType === 'ADMIN' && (
        <div className="rounded-2xl border border-violet-200 bg-violet-50/60 px-5 py-4 flex items-start gap-3">
          <span className="inline-flex w-8 h-8 shrink-0 items-center justify-center rounded-lg bg-violet-600 text-white text-xs font-bold">AI</span>
          <div>
            <p className="text-sm font-bold text-violet-800">AI 자동 카테고리 분류</p>
            <p className="text-xs text-violet-600/90 mt-1 leading-relaxed">
              문의 등록 후 Gemini가 내용을 분석해 카테고리와 답변 초안을 생성합니다.
              본사 관리자가 상세 화면에서 AI 초안을 확인하고 적용할 수 있습니다.
            </p>
          </div>
        </div>
      )}

      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
        <form onSubmit={handleSubmit} className="p-8 space-y-6">

          {/* 수신 대상 선택 */}
          <div>
            <label className="block text-sm font-bold text-slate-700 mb-3">
              수신 대상 <span className="text-rose-500">*</span>
            </label>
            <div className="flex gap-3">
              <label className={`flex-1 flex items-center gap-3 p-4 rounded-xl border-2 cursor-pointer transition-all ${
                targetType === 'ADMIN'
                  ? 'border-indigo-500 bg-indigo-50'
                  : 'border-slate-200 bg-white hover:border-slate-300'
              }`}>
                <input
                  type="radio"
                  name="targetType"
                  value="ADMIN"
                  checked={targetType === 'ADMIN'}
                  onChange={() => setTargetType('ADMIN')}
                  className="accent-indigo-600"
                />
                <div>
                  <p className="text-sm font-bold text-slate-800">본사 (HQ)</p>
                  <p className="text-xs text-slate-500 mt-0.5">발주, 시스템, 정책 등 본사 관련 문의</p>
                </div>
              </label>

              {/* 직원만 점주에게 문의 가능 (점주는 본사에만 문의) */}
              {!isOwner && (
                <label className={`flex-1 flex items-center gap-3 p-4 rounded-xl border-2 cursor-pointer transition-all ${
                  targetType === 'OWNER'
                    ? 'border-amber-500 bg-amber-50'
                    : 'border-slate-200 bg-white hover:border-slate-300'
                }`}>
                  <input
                    type="radio"
                    name="targetType"
                    value="OWNER"
                    checked={targetType === 'OWNER'}
                    onChange={() => setTargetType('OWNER')}
                    className="accent-amber-600"
                  />
                  <div>
                    <p className="text-sm font-bold text-slate-800">점주</p>
                    <p className="text-xs text-slate-500 mt-0.5">근무, 재고, 매장 내부 관련 문의</p>
                  </div>
                </label>
              )}
            </div>
          </div>

          {/* 제목 */}
          <div>
            <label className="block text-sm font-bold text-slate-700 mb-2">제목 <span className="text-rose-500">*</span></label>
            <input
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="문의 제목을 입력하세요"
              className="w-full px-4 py-3 bg-slate-50 border border-slate-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40 focus:border-indigo-400 transition-all text-sm"
              required
            />
          </div>

          {/* 내용 */}
          <div>
            <label className="block text-sm font-bold text-slate-700 mb-2">내용 <span className="text-rose-500">*</span></label>
            <textarea
              value={content}
              onChange={(e) => setContent(e.target.value)}
              rows={12}
              placeholder="문의하실 내용을 상세히 적어주세요."
              className="w-full px-4 py-3 bg-slate-50 border border-slate-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40 focus:border-indigo-400 transition-all text-sm resize-none"
              required
            />
          </div>

          {/* 첨부파일 */}
          <div>
            <label className="block text-sm font-bold text-slate-700 mb-2">첨부 파일</label>
            <div className="flex items-center gap-4">
              <input type="file" ref={fileInputRef} onChange={handleFileChange} className="hidden" id="file-upload" />
              <label
                htmlFor="file-upload"
                className="cursor-pointer flex items-center gap-2 px-4 py-2.5 bg-slate-100 text-slate-600 font-medium rounded-xl hover:bg-slate-200 transition-colors text-sm border border-slate-200"
              >
                <svg className="w-4 h-4 text-slate-500" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor">
                  <path strokeLinecap="round" strokeLinejoin="round" d="M19.5 14.25v-2.625a3.375 3.375 0 0 0-3.375-3.375h-1.5A1.125 1.125 0 0 1 13.5 7.125v-1.5a3.375 3.375 0 0 0-3.375-3.375H8.25m2.25 0H5.625c-.621 0-1.125.504-1.125 1.125v17.25c0 .621.504 1.125 1.125 1.125h12.75c.621 0 1.125-.504 1.125-1.125V11.25a9 9 0 0 0-9-9Z" />
                </svg>
                파일 선택
              </label>
              {file && (
                <div className="flex items-center gap-2 px-3 py-2 bg-indigo-50 border border-indigo-100 rounded-lg text-sm text-indigo-700">
                  <span className="truncate max-w-[200px]">{file.name}</span>
                  <button type="button" onClick={handleRemoveFile} className="text-indigo-400 hover:text-rose-500">
                    <svg className="w-4 h-4" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor"><path strokeLinecap="round" strokeLinejoin="round" d="M6 18L18 6M6 6l12 12" /></svg>
                  </button>
                </div>
              )}
            </div>
            <p className="text-xs text-slate-400 mt-2">10MB 이하의 이미지(JPG, PNG) 또는 문서(PDF) 파일을 첨부할 수 있습니다.</p>
          </div>

          {/* 하단 버튼 */}
          <div className="pt-6 border-t border-slate-100 flex justify-end gap-3">
            <button
              type="button"
              onClick={() => navigate(-1)}
              disabled={submitting}
              className="px-6 py-3 text-sm font-medium rounded-xl bg-white border border-slate-200 text-slate-600 hover:bg-slate-50 transition-colors"
            >
              취소
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="flex items-center gap-2 px-8 py-3 text-sm font-bold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-60 transition-all shadow-md shadow-indigo-200"
            >
              {submitting ? <Spinner size="sm" className="text-white" /> : '문의 등록하기'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
