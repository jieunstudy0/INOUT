/** 알림이 쌓이는 자리. 확인 창(z-110·120)보다 위(z-130)라 창이 열려 있어도 가려지지 않는다. 휴대폰은 위쪽 가로 전체. */
export default function ToastContainer() {
  return (
    <div
      id="toast-container"
      aria-live="polite"
      className="fixed top-4 left-4 right-4 sm:left-auto sm:w-[400px] z-[130] flex flex-col gap-3 pointer-events-none"
    />
  );
}
