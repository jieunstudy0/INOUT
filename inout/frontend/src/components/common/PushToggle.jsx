import { useEffect, useState } from 'react';
import { disablePush, enablePush, pushState } from '../../utils/push';
import { Toast } from '../../utils/toast';

const NOTE = {
  on: '앱을 열지 않아도 재고 부족과 배송 도착을 이 기기로 알려 드립니다.',
  off: '켜면 앱을 열지 않아도 재고 부족과 배송 도착을 이 기기로 알려 드립니다.',
  denied: '이 브라우저에서 알림이 막혀 있습니다. 브라우저의 사이트 설정에서 알림을 허용한 뒤 다시 열어 주세요.',
  install: '아이폰은 사파리의 공유 버튼에서 [홈 화면에 추가]를 한 뒤, 그 앱으로 열면 켤 수 있습니다.',
};

/** 이 기기에서 휴대폰 알림 켜고 끄기. 쓸 수 없는 브라우저·서버에서는 보이지 않는다 */
export default function PushToggle() {
  const [state, setState] = useState(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    pushState().then(setState).catch(() => setState('unavailable'));
  }, []);

  if (!NOTE[state]) return null;
  const on = state === 'on';

  const toggle = async () => {
    setBusy(true);
    try {
      if (on) {
        await disablePush();
        setState('off');
      } else {
        setState(await enablePush());
      }
    } catch (err) {
      // 서버 오류는 인터셉터가 알린다. 여기서는 브라우저가 등록을 거절한 경우만 알린다
      if (!err?.isAxiosError) Toast.error('이 브라우저에서 알림을 켜지 못했습니다. 잠시 뒤 다시 시도해 주세요.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="flex items-center gap-4 rounded-2xl border border-slate-200 bg-white px-4 py-3">
      <div className="min-w-0 flex-1">
        <p className="text-sm font-semibold text-slate-800">이 기기에서 알림 받기</p>
        <p className="mt-0.5 text-xs text-slate-500 break-keep">{NOTE[state]}</p>
      </div>
      {(on || state === 'off') && (
        <button type="button" role="switch" aria-checked={on} aria-label="이 기기에서 알림 받기" onClick={toggle} disabled={busy}
          className={`relative shrink-0 w-12 h-7 rounded-full transition-colors disabled:opacity-50 ${on ? 'bg-indigo-600' : 'bg-slate-300'}`}>
          <span className={`absolute top-1 left-1 w-5 h-5 rounded-full bg-white shadow transition-transform ${on ? 'translate-x-5' : ''}`} />
        </button>
      )}
    </div>
  );
}
