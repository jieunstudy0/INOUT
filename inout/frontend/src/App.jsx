import { BrowserRouter, Routes, Route, Navigate, useLocation } from 'react-router-dom';
import Layout from './components/layout/Layout';
import OwnerLayout from './components/layout/OwnerLayout';
import RoleGuard from './components/auth/RoleGuard';
import LoginPage from './pages/LoginPage';
import FindAccountPage from './pages/FindAccountPage';
import ResetPasswordPage from './pages/ResetPasswordPage';
import OAuth2CallbackPage from './pages/OAuth2CallbackPage';
import DashboardPage from './pages/admin/AdminDashboard';
import DashboardEmpPage from './pages/emp/EmpDashboard';
import OrderAdmPage from './pages/OrderAdmPage';
import StockPage from './pages/StockPage';
import StockEmpPage from './pages/StockEmpPage';
import StockCountEmpPage from './pages/StockCountEmpPage';
import StockCountOwnerPage from './pages/StockCountOwnerPage';
import StoreStockOwnerPage from './pages/StoreStockOwnerPage';
import StoreReceiptPage from './pages/StoreReceiptPage';
import StoreReceiptDetailPage from './pages/StoreReceiptDetailPage';
import NotificationsPage from './pages/NotificationsPage';
import ChangeRequestsPage from './pages/ChangeRequestsPage';
import ChangeRequestDetailPage from './pages/ChangeRequestDetailPage';
import StockDetailAdmPage from './pages/StockDetailAdmPage';
import StockEmpDetailPage from './pages/StockEmpDetailPage';
import StoreStockOwnerDetailPage from './pages/StoreStockOwnerDetailPage';
import UserDetailAdmPage from './pages/UserDetailAdmPage';
import UserDetailOwnerPage from './pages/UserDetailOwnerPage';
import CartEmpPage from './pages/CartEmpPage';
import OrderEmpPage from './pages/OrderEmpPage';
import ToastContainer from './components/common/ToastContainer';
import DialogHost from './components/common/DialogHost';
import InquiryAdmPage from './pages/InquiryAdmPage';
import InquiryEmpPage from './pages/InquiryEmpPage';
import InquiryCreatePage from './pages/InquiryCreatePage';
import ProfileEmpPage from './pages/ProfileEmpPage';
import StockUseEmpPage from './pages/StockUseEmpPage';
import StockUseEmpDetailPage from './pages/StockUseEmpDetailPage';
import DepositEmpPage from './pages/DepositEmpPage';
import EmpDepositHistoryDetailPage from './pages/emp/EmpDepositHistoryDetailPage';
import DepositRequestsEmpPage from './pages/DepositRequestsEmpPage';
import PaymentEmpPage from './pages/PaymentEmpPage';
import InquiryDetailEmpPage from './pages/InquiryDetailEmpPage';
import UserAdmPage from './pages/UserAdmPage';
import InquiryDetailAdmPage from './pages/InquiryDetailAdmPage';
import InquiryOwnerPage from './pages/InquiryOwnerPage';
import InquiryDetailOwnerPage from './pages/InquiryDetailOwnerPage';
import DepositChargesAdmPage from './pages/admin/deposit/DepositChargesAdmPage';
import DepositChargeDetailAdmPage from './pages/admin/deposit/DepositChargeDetailAdmPage';
import DepositHistoryAdmPage from './pages/admin/deposit/DepositHistoryAdmPage';
import DepositHistoryDetailAdmPage from './pages/admin/deposit/DepositHistoryDetailAdmPage';
import DepositManualAdmPage from './pages/admin/deposit/DepositManualAdmPage';
import CardCancelsAdmPage from './pages/admin/deposit/CardCancelsAdmPage';
import CardCancelDetailAdmPage from './pages/admin/deposit/CardCancelDetailAdmPage';
import ItemCostAdmPage from './pages/admin/sales/ItemCostAdmPage';
import SupplySalesAdmPage from './pages/admin/sales/SupplySalesAdmPage';
import ContractDetailPage from './pages/ContractDetailPage';
import ContractListPage from './pages/ContractListPage';
import DeliveryAdmPage from './pages/DeliveryAdmPage';
import InboundAdmPage from './pages/InboundAdmPage';
import InboundDetailAdmPage from './pages/InboundDetailAdmPage';
import DeliveryDetailAdmPage from './pages/DeliveryDetailAdmPage';
import DeliveryDetailStorePage from './pages/DeliveryDetailStorePage';
import DeliveryStorePage from './pages/DeliveryStorePage';
import OrderDetailStorePage from './pages/OrderDetailStorePage';
import SignupPage from './pages/SignupPage';
import SignupApprovalAdmPage from './pages/SignupApprovalAdmPage';
import ReceiptsAdmPage from './pages/ReceiptsAdmPage';
import VacationEmpPage from './pages/VacationEmpPage';
import VacationRegisterEmpPage from './pages/VacationRegisterEmpPage';
import VacationEmpDetailPage from './pages/VacationEmpDetailPage';
import VacationAdmPage from './pages/VacationAdmPage';
import OwnerDashboard from './pages/owner/OwnerDashboard';
import OwnerUserManagement from './pages/OwnerUserManagement';
import OwnerDepositRequestsPage from './pages/owner/OwnerDepositRequestsPage';
import OwnerCardPayPage from './pages/owner/OwnerCardPayPage';
import OwnerCardPayResultPage from './pages/owner/OwnerCardPayResultPage';
import OwnerDepositManagement from './pages/OwnerDepositManagement';
import OwnerDepositHistoryDetailPage from './pages/owner/OwnerDepositHistoryDetailPage';
import OwnerOrderList from './pages/OwnerOrderList';
import OwnerLeaveApproval from './pages/OwnerLeaveApproval';
import OrderAdmDetailPage from './pages/OrderAdmDetailPage';
import HqPurchaseCreatePage from './pages/HqPurchaseCreatePage';
import FactoryAdmPage from './pages/FactoryAdmPage';
import { resolveHomeFromToken } from './utils/roleUtils';
import SocialOnboardingPage from './pages/SocialOnboardingPage';
import NavigationBridge from './components/common/NavigationBridge';

/** 예전 [발주·배송 → 이상 신고] 주소: ?orderId= 를 그대로 붙여 [매장 수정 요청 (이상 신고)]의 배송 이상 탭으로 */
function DeliveryIssuesRedirect() {
  const { search } = useLocation();
  const orderId = new URLSearchParams(search).get('orderId');
  return <Navigate to={`/admin/requests?category=DELIVERY_ISSUE${orderId ? `&orderId=${orderId}` : ''}`} replace />;
}

function NotFound() {
  return (
    <div className="flex flex-col items-center justify-center py-20 text-slate-400">
      <p className="text-5xl font-bold text-slate-200 mb-4">404</p>
      <p className="text-sm font-medium">페이지를 찾을 수 없습니다.</p>
    </div>
  );
}

function HomeRedirect() {
  const token = localStorage.getItem('accessToken');
  if (!token) return <Navigate to="/login" replace />;
  return <Navigate to={resolveHomeFromToken(token)} replace />;
}

export default function App() {
  return (
    <BrowserRouter>
      <NavigationBridge />
      <ToastContainer />
      <DialogHost />
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/oauth2/callback" element={<OAuth2CallbackPage />} />
        <Route path="/onboarding/complete-profile" element={<SocialOnboardingPage />} />
        <Route path="/find-account" element={<FindAccountPage />} />
        <Route path="/signup" element={<SignupPage />} />
        <Route path="/reset-password" element={<ResetPasswordPage />} />

        {/* 관리자 / 직원 — 기존 Layout */}
        <Route
          element={(
            <RoleGuard>
              <Layout />
            </RoleGuard>
          )}
        >
          <Route path="/admin/dashboard" element={<DashboardPage />} />
          <Route path="/admin/orders" element={<OrderAdmPage />} />
          <Route path="/admin/inbound" element={<InboundAdmPage />} />
          <Route path="/admin/inbound/new" element={<HqPurchaseCreatePage />} />
          <Route path="/admin/inbound/:id" element={<InboundDetailAdmPage />} />
          <Route path="/admin/factory" element={<FactoryAdmPage />} />
          <Route path="/admin/orders/:orderId" element={<OrderAdmDetailPage />} />
          <Route path="/admin/stock" element={<StockPage />} />
          <Route path="/admin/stock/:itemId" element={<StockDetailAdmPage />} />
          <Route path="/admin/inquiries" element={<InquiryAdmPage />} />
          <Route path="/admin/signups" element={<SignupApprovalAdmPage />} />
          <Route path="/admin/users" element={<UserAdmPage />} />
          <Route path="/admin/users/:userId" element={<UserDetailAdmPage />} />
          <Route path="/admin/inquiries/:inquiryId" element={<InquiryDetailAdmPage />} />
          <Route path="/admin/deposit" element={<Navigate to="/admin/deposit/charges" replace />} />
          <Route path="/admin/deposit/charges" element={<DepositChargesAdmPage />} />
          <Route path="/admin/deposit/charges/:chargeId" element={<DepositChargeDetailAdmPage />} />
          <Route path="/admin/deposit/history" element={<DepositHistoryAdmPage />} />
          <Route path="/admin/deposit/history/:historyId" element={<DepositHistoryDetailAdmPage />} />
          <Route path="/admin/deposit/manual" element={<DepositManualAdmPage />} />
          <Route path="/admin/deposit/card-cancels" element={<CardCancelsAdmPage />} />
          <Route path="/admin/deposit/card-cancels/:cancelId" element={<CardCancelDetailAdmPage />} />
          <Route path="/admin/sales" element={<SupplySalesAdmPage />} />
          <Route path="/admin/sales/costs" element={<ItemCostAdmPage />} />
          <Route path="/admin/delivery" element={<DeliveryAdmPage />} />
          <Route path="/admin/delivery/:orderId" element={<DeliveryDetailAdmPage />} />
          <Route path="/admin/receipts" element={<ReceiptsAdmPage />} />
          {/* 예전 [이상 신고] 주소(예전 알림 링크 포함)는 [매장 수정 요청 (이상 신고)]의 배송 이상 탭으로 보낸다 */}
          <Route path="/admin/delivery-issues" element={<DeliveryIssuesRedirect />} />
          <Route path="/admin/leaves" element={<VacationAdmPage />} />
          <Route path="/admin/contracts" element={<ContractListPage role="admin" />} />
          <Route path="/admin/contracts/:id" element={<ContractDetailPage role="admin" />} />
          <Route path="/admin/notifications" element={<NotificationsPage />} />
          <Route path="/admin/requests" element={<ChangeRequestsPage role="admin" />} />
          <Route path="/admin/requests/:id" element={<ChangeRequestDetailPage role="admin" />} />

          <Route path="/emp/dashboard" element={<DashboardEmpPage />} />
          <Route path="/emp/stocks" element={<StockEmpPage />} />
          <Route path="/emp/stocks/:itemId" element={<StockEmpDetailPage />} />
          <Route path="/emp/stock-use" element={<StockUseEmpPage />} />
          <Route path="/emp/stock-use/:storeStockId" element={<StockUseEmpDetailPage />} />
          <Route path="/emp/stock-counts" element={<StockCountEmpPage />} />
          <Route path="/emp/deliveries" element={<DeliveryStorePage role="emp" />} />
          <Route path="/emp/deliveries/:orderId" element={<DeliveryDetailStorePage role="emp" />} />
          <Route path="/emp/receipts" element={<StoreReceiptPage role="emp" />} />
          <Route path="/emp/receipts/:orderId" element={<StoreReceiptDetailPage role="emp" />} />
          <Route path="/emp/notifications" element={<NotificationsPage />} />
          <Route path="/emp/requests" element={<ChangeRequestsPage role="emp" />} />
          <Route path="/emp/requests/:id" element={<ChangeRequestDetailPage role="emp" />} />
          <Route path="/emp/cart" element={<CartEmpPage />} />
          <Route path="/emp/orders" element={<OrderEmpPage />} />
          <Route path="/emp/orders/:orderId" element={<OrderDetailStorePage role="emp" />} />
          <Route path="/emp/inquiries" element={<InquiryEmpPage />} />
          <Route path="/emp/inquiries/new" element={<InquiryCreatePage />} />
          <Route path="/emp/inquiries/:inquiryId" element={<InquiryDetailEmpPage />} />
          <Route path="/emp/contracts" element={<ContractListPage role="emp" />} />
          <Route path="/emp/contracts/:id" element={<ContractDetailPage role="emp" />} />
          <Route path="/emp/leaves" element={<VacationEmpPage />} />
          <Route path="/emp/leaves/register" element={<VacationRegisterEmpPage />} />
          <Route path="/emp/leaves/drafts/:draftId" element={<VacationRegisterEmpPage />} />
          <Route path="/emp/leaves/:id" element={<VacationEmpDetailPage />} />
          <Route path="/emp/profile" element={<ProfileEmpPage />} />
          <Route path="/emp/deposit" element={<DepositEmpPage />} />
          <Route path="/emp/deposit/history/:historyId" element={<EmpDepositHistoryDetailPage />} />
          <Route path="/emp/deposit/requests" element={<DepositRequestsEmpPage />} />
          <Route path="/emp/payment/:orderId" element={<PaymentEmpPage />} />
        </Route>

        {/* 가맹점주 — OwnerLayout + ROLE_OWNER 가드 */}
        <Route
          path="/owner"
          element={(
            <RoleGuard allow="OWNER">
              <OwnerLayout />
            </RoleGuard>
          )}
        >
          <Route index element={<Navigate to="dashboard" replace />} />
          <Route path="dashboard" element={<OwnerDashboard />} />
          <Route path="users" element={<OwnerUserManagement />} />
          <Route path="users/:userId" element={<UserDetailOwnerPage />} />
          <Route path="deposit" element={<OwnerDepositManagement />} />
          <Route path="deposit/history/:historyId" element={<OwnerDepositHistoryDetailPage />} />
          <Route path="deposit/requests" element={<OwnerDepositRequestsPage />} />
          <Route path="deposit/card-pay" element={<OwnerCardPayPage />} />
          <Route path="deposit/card-pay/success" element={<OwnerCardPayResultPage outcome="success" />} />
          <Route path="deposit/card-pay/fail" element={<OwnerCardPayResultPage outcome="fail" />} />
          <Route path="orders" element={<OwnerOrderList />} />
          <Route path="orders/:orderId" element={<OrderDetailStorePage role="owner" />} />
          <Route path="deliveries" element={<DeliveryStorePage role="owner" />} />
          <Route path="deliveries/:orderId" element={<DeliveryDetailStorePage role="owner" />} />
          <Route path="leaves" element={<OwnerLeaveApproval />} />
          <Route path="contracts" element={<ContractListPage role="owner" />} />
          <Route path="contracts/:id" element={<ContractDetailPage role="owner" />} />
          <Route path="store-stocks" element={<StoreStockOwnerPage />} />
          <Route path="store-stocks/:storeStockId" element={<StoreStockOwnerDetailPage />} />
          <Route path="stock-counts" element={<StockCountOwnerPage />} />
          <Route path="receipts" element={<StoreReceiptPage role="owner" />} />
          <Route path="receipts/:orderId" element={<StoreReceiptDetailPage role="owner" />} />
          <Route path="notifications" element={<NotificationsPage />} />
          <Route path="requests" element={<ChangeRequestsPage role="owner" />} />
          <Route path="requests/:id" element={<ChangeRequestDetailPage role="owner" />} />
          <Route path="inquiries" element={<InquiryOwnerPage />} />
          <Route path="inquiries/new" element={<InquiryCreatePage />} />
          <Route path="inquiries/:inquiryId" element={<InquiryDetailOwnerPage />} />
          {/* 하위 호환 별칭 */}
          <Route path="vacation" element={<Navigate to="/owner/leaves" replace />} />
          <Route path="delivery" element={<Navigate to="/owner/deliveries" replace />} />
        </Route>

        <Route path="/" element={<HomeRedirect />} />
        <Route path="*" element={<NotFound />} />
      </Routes>
    </BrowserRouter>
  );
}
