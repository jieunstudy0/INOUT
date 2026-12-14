import { matchPath } from 'react-router-dom';

/** 주소에 번호가 들어가는 화면 (App.jsx와 같은 모양). 레이아웃에서는 안쪽 화면의 useParams를 읽을 수 없어 여기서 다시 맞춰 본다 */
const DETAIL_PATTERNS = [
  '/owner/orders/:orderId',
  '/owner/deliveries/:orderId',
  '/owner/receipts/:orderId',
  '/owner/store-stocks/:storeStockId',
  '/owner/inquiries/:inquiryId',
  '/owner/requests/:requestId',
  '/owner/contracts/:contractId',
  '/owner/users/:staffId',
  '/emp/orders/:orderId',
  '/emp/deliveries/:orderId',
  '/emp/receipts/:orderId',
  '/emp/payment/:orderId',
  '/emp/stocks/:itemId',
  '/emp/stock-use/:storeStockId',
  '/emp/inquiries/:inquiryId',
  '/emp/requests/:requestId',
  '/emp/contracts/:contractId',
  '/emp/leaves/drafts/:savedFormId',
  '/emp/leaves/:leaveId',
  '/admin/orders/:orderId',
  '/admin/delivery/:orderId',
  '/admin/inbound/:purchaseId',
  '/admin/stock/:itemId',
  '/admin/users/:personId',
  '/admin/inquiries/:inquiryId',
  '/admin/requests/:requestId',
  '/admin/contracts/:contractId',
  '/admin/deposit/charges/:chargeId',
  '/admin/deposit/card-cancels/:cancelId',
];

/** 예: /owner/orders/431 → { path: '/owner/orders/:orderId', params: { orderId: '431' } } */
export function pageContext(pathname) {
  for (const pattern of DETAIL_PATTERNS) {
    const match = matchPath(pattern, pathname);
    // '/owner/inquiries/new'처럼 번호가 아닌 주소는 상세가 아니다
    if (match && Object.values(match.params).every((v) => /^\d+$/.test(v))) {
      return { path: pattern, params: match.params };
    }
  }
  return { path: pathname, params: {} };
}
