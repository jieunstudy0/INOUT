/**
 * 토스페이먼츠 결제 SDK(v2)를 처음 쓸 때 한 번만 불러온다.
 * 패키지로 넣지 않고 토스가 안내하는 주소에서 받는다 (결제창 보안 업데이트를 토스가 직접 반영한다).
 */
const SDK_URL = 'https://js.tosspayments.com/v2/standard';
let loading = null;

export function loadTossPayments() {
  if (window.TossPayments) return Promise.resolve(window.TossPayments);
  if (!loading) {
    loading = new Promise((resolve, reject) => {
      const script = document.createElement('script');
      script.src = SDK_URL;
      script.async = true;
      script.onload = () => (window.TossPayments ? resolve(window.TossPayments) : reject(new Error('결제 모듈을 불러오지 못했습니다.')));
      script.onerror = () => { loading = null; reject(new Error('결제 모듈을 불러오지 못했습니다.')); };
      document.head.appendChild(script);
    });
  }
  return loading;
}

/** 결제창으로 넘어가기 전 주문 정보를 잠깐 맡겨 둔다 (결제 화면을 새로고침해도 이어서 결제할 수 있게) */
const KEY = (orderId) => `inout:card-charge:${orderId}`;
export function savePendingCharge(prepared) {
  sessionStorage.setItem(KEY(prepared.orderId), JSON.stringify(prepared));
}
export function readPendingCharge(orderId) {
  try {
    return JSON.parse(sessionStorage.getItem(KEY(orderId)) || 'null');
  } catch {
    return null;
  }
}
export function clearPendingCharge(orderId) {
  sessionStorage.removeItem(KEY(orderId));
}
