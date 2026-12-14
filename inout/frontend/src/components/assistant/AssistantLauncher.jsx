import { useCallback, useEffect, useRef, useState } from 'react';
import AssistantPanel from './AssistantPanel';

/**
 * 오른쪽 아래 둥근 버튼과 채팅 창.
 *
 * 층(z): 화면의 창(z-50부터)보다 낮아 창을 가리지 않는다. 휴대폰·태블릿(lg 미만)에서는 헤더(z-40)보다도 낮게 두어,
 * 헤더 안에서 열리는 햄버거 메뉴가 버튼을 저절로 덮는다.
 */
export default function AssistantLauncher() {
  const [open, setOpen] = useState(false);
  const button = useRef(null);
  const wasOpen = useRef(false);

  const close = useCallback(() => setOpen(false), []);

  // 닫으면 키보드 초점을 버튼으로 돌려준다
  useEffect(() => {
    if (wasOpen.current && !open) button.current?.focus({ preventScroll: true });
    wasOpen.current = open;
  }, [open]);

  return (
    <>
      {open && <AssistantPanel onClose={close} />}
      <button ref={button} type="button" onClick={() => setOpen((v) => !v)}
        aria-label={open ? 'AI 어시스턴트 닫기' : 'AI 어시스턴트 열기'} aria-expanded={open}
        className="fixed right-4 bottom-4 md:right-6 md:bottom-6 z-[35] lg:z-[45] w-[52px] h-[52px] md:w-14 md:h-14 rounded-full bg-indigo-600 text-white flex items-center justify-center shadow-[0_4px_16px_rgb(5_23_102/0.28)] hover:bg-indigo-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-indigo-600">
        <svg className="w-6 h-6" fill="none" viewBox="0 0 24 24" strokeWidth="1.8" stroke="currentColor" aria-hidden="true">
          <path strokeLinecap="round" strokeLinejoin="round"
            d={open ? 'M19.5 8.25l-7.5 7.5-7.5-7.5'
              : 'M8.625 9.75h6.75m-6.75 3h4.5M12 20.25c4.97 0 9-3.694 9-8.25s-4.03-8.25-9-8.25S3 7.444 3 12c0 2.104.859 4.023 2.273 5.48.432.447.74 1.04.586 1.641a4.483 4.483 0 01-.923 1.785A5.969 5.969 0 006 21c1.282 0 2.47-.402 3.445-1.087.81.22 1.668.337 2.555.337z'} />
        </svg>
      </button>
    </>
  );
}
