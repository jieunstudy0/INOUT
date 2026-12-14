package com.jstudy.inout.ai.agent.link;

import com.jstudy.inout.ai.agent.tool.AgentRole;
import java.util.Arrays;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 어시스턴트가 안내할 수 있는 기존 화면 전부. 여기 없는 화면으로 가는 버튼은 만들 수 없다.
 * 경로는 frontend/src/App.jsx와 같아야 한다 (AgentRouteTest가 확인한다).
 */
@Getter
@RequiredArgsConstructor
public enum AgentRoute {
    // 직원
    EMP_DASHBOARD(AgentRole.EMPLOYEE, "/emp/dashboard", "대시보드 보기", "dashboard"),
    EMP_STORE_STOCKS(AgentRole.EMPLOYEE, "/emp/stock-use", "매장 재고 보기", "stock"),
    EMP_STORE_STOCK_DETAIL(AgentRole.EMPLOYEE, "/emp/stock-use/{id}", "재고 상세 보기", "stock"),
    EMP_HQ_ITEMS(AgentRole.EMPLOYEE, "/emp/stocks", "본사 상품 보기", "stock"),
    EMP_HQ_ITEM_DETAIL(AgentRole.EMPLOYEE, "/emp/stocks/{id}", "상품 상세 보기", "stock"),
    EMP_CART(AgentRole.EMPLOYEE, "/emp/cart", "장바구니 보기", "order"),
    EMP_ORDERS(AgentRole.EMPLOYEE, "/emp/orders", "발주 내역 보기", "order"),
    EMP_ORDER_DETAIL(AgentRole.EMPLOYEE, "/emp/orders/{id}", "발주 상세 보기", "order"),
    EMP_DELIVERIES(AgentRole.EMPLOYEE, "/emp/deliveries", "배송 현황 보기", "delivery"),
    EMP_DELIVERY_DETAIL(AgentRole.EMPLOYEE, "/emp/deliveries/{id}", "배송 상세 보기", "delivery"),
    EMP_RECEIPT_DETAIL(AgentRole.EMPLOYEE, "/emp/receipts/{id}", "수령 확인하기", "stock"),
    EMP_RECEIPTS(AgentRole.EMPLOYEE, "/emp/receipts", "수령 확인하기", "stock"),
    EMP_STOCK_COUNTS(AgentRole.EMPLOYEE, "/emp/stock-counts", "재고 실사 보기", "stock"),
    EMP_LEAVES(AgentRole.EMPLOYEE, "/emp/leaves", "연차 내역 보기", "leave"),
    EMP_LEAVE_DETAIL(AgentRole.EMPLOYEE, "/emp/leaves/{id}", "연차 상세 보기", "leave"),
    EMP_LEAVE_REGISTER(AgentRole.EMPLOYEE, "/emp/leaves/register", "연차 신청하기", "leave"),
    EMP_LEAVE_DRAFT(AgentRole.EMPLOYEE, "/emp/leaves/drafts/{id}", "저장한 신청서 보기", "leave"),
    EMP_DEPOSIT(AgentRole.EMPLOYEE, "/emp/deposit", "매장 예치금 보기", "deposit"),
    EMP_DEPOSIT_REQUESTS(AgentRole.EMPLOYEE, "/emp/deposit/requests", "충전 요청 보기", "deposit"),
    EMP_INQUIRIES(AgentRole.EMPLOYEE, "/emp/inquiries", "문의 내역 보기", "inquiry"),
    EMP_INQUIRY_DETAIL(AgentRole.EMPLOYEE, "/emp/inquiries/{id}", "문의 상세 보기", "inquiry"),
    EMP_INQUIRY_NEW(AgentRole.EMPLOYEE, "/emp/inquiries/new", "문의 작성하기", "inquiry"),
    EMP_REQUESTS(AgentRole.EMPLOYEE, "/emp/requests", "수정 요청 보기", "request"),
    EMP_REQUEST_DETAIL(AgentRole.EMPLOYEE, "/emp/requests/{id}", "요청 상세 보기", "request"),
    EMP_NOTIFICATIONS(AgentRole.EMPLOYEE, "/emp/notifications", "알림 보기", "notification"),

    // 점주
    OWNER_DASHBOARD(AgentRole.OWNER, "/owner/dashboard", "대시보드 보기", "dashboard"),
    OWNER_STORE_STOCKS(AgentRole.OWNER, "/owner/store-stocks", "매장 재고 보기", "stock"),
    OWNER_STORE_STOCK_DETAIL(AgentRole.OWNER, "/owner/store-stocks/{id}", "재고 상세 보기", "stock"),
    OWNER_ORDERS(AgentRole.OWNER, "/owner/orders", "발주 내역 보기", "order"),
    OWNER_ORDER_DETAIL(AgentRole.OWNER, "/owner/orders/{id}", "발주 상세 보기", "order"),
    OWNER_DELIVERIES(AgentRole.OWNER, "/owner/deliveries", "배송 현황 보기", "delivery"),
    OWNER_DELIVERY_DETAIL(AgentRole.OWNER, "/owner/deliveries/{id}", "배송 상세 보기", "delivery"),
    OWNER_RECEIPT_DETAIL(AgentRole.OWNER, "/owner/receipts/{id}", "수령 확인하기", "stock"),
    OWNER_RECEIPTS(AgentRole.OWNER, "/owner/receipts", "수령 확인하기", "stock"),
    OWNER_STOCK_COUNTS(AgentRole.OWNER, "/owner/stock-counts", "재고 실사 보기", "stock"),
    OWNER_LEAVES(AgentRole.OWNER, "/owner/leaves", "연차 신청 보기", "leave"),
    OWNER_USERS(AgentRole.OWNER, "/owner/users", "직원 목록 보기", "user"),
    OWNER_USER_DETAIL(AgentRole.OWNER, "/owner/users/{id}", "직원 상세 보기", "user"),
    OWNER_DEPOSIT(AgentRole.OWNER, "/owner/deposit", "매장 예치금 보기", "deposit"),
    OWNER_DEPOSIT_REQUESTS(AgentRole.OWNER, "/owner/deposit/requests", "충전 요청 보기", "deposit"),
    OWNER_INQUIRIES(AgentRole.OWNER, "/owner/inquiries", "문의 내역 보기", "inquiry"),
    OWNER_INQUIRY_DETAIL(AgentRole.OWNER, "/owner/inquiries/{id}", "문의 상세 보기", "inquiry"),
    OWNER_INQUIRY_NEW(AgentRole.OWNER, "/owner/inquiries/new", "문의 작성하기", "inquiry"),
    OWNER_REQUESTS(AgentRole.OWNER, "/owner/requests", "수정 요청 보기", "request"),
    OWNER_REQUEST_DETAIL(AgentRole.OWNER, "/owner/requests/{id}", "요청 상세 보기", "request"),
    OWNER_NOTIFICATIONS(AgentRole.OWNER, "/owner/notifications", "알림 보기", "notification"),

    // 본사
    ADMIN_DASHBOARD(AgentRole.ADMIN, "/admin/dashboard", "대시보드 보기", "dashboard"),
    ADMIN_ORDERS(AgentRole.ADMIN, "/admin/orders", "발주 목록 보기", "order"),
    ADMIN_ORDER_DETAIL(AgentRole.ADMIN, "/admin/orders/{id}", "발주 상세 보기", "order"),
    ADMIN_STOCK(AgentRole.ADMIN, "/admin/stock", "본사 재고 보기", "stock"),
    ADMIN_STOCK_DETAIL(AgentRole.ADMIN, "/admin/stock/{id}", "재고 상세 보기", "stock"),
    ADMIN_INBOUND(AgentRole.ADMIN, "/admin/inbound", "입고 목록 보기", "stock"),
    ADMIN_DELIVERIES(AgentRole.ADMIN, "/admin/delivery", "배송 현황 보기", "delivery"),
    ADMIN_DELIVERY_DETAIL(AgentRole.ADMIN, "/admin/delivery/{id}", "배송 상세 보기", "delivery"),
    ADMIN_CHARGES(AgentRole.ADMIN, "/admin/deposit/charges", "충전 요청 보기", "deposit"),
    ADMIN_DEPOSIT_HISTORY(AgentRole.ADMIN, "/admin/deposit/history", "예치금 내역 보기", "deposit"),
    ADMIN_LEAVES(AgentRole.ADMIN, "/admin/leaves", "연차 현황 보기", "leave"),
    ADMIN_USERS(AgentRole.ADMIN, "/admin/users", "사용자 목록 보기", "user"),
    ADMIN_USER_DETAIL(AgentRole.ADMIN, "/admin/users/{id}", "사용자 상세 보기", "user"),
    ADMIN_INQUIRIES(AgentRole.ADMIN, "/admin/inquiries", "문의 목록 보기", "inquiry"),
    ADMIN_INQUIRY_DETAIL(AgentRole.ADMIN, "/admin/inquiries/{id}", "문의 상세 보기", "inquiry"),
    ADMIN_REQUESTS(AgentRole.ADMIN, "/admin/requests", "수정 요청 보기", "request"),
    ADMIN_REQUEST_DETAIL(AgentRole.ADMIN, "/admin/requests/{id}", "요청 상세 보기", "request"),
    ADMIN_NOTIFICATIONS(AgentRole.ADMIN, "/admin/notifications", "알림 보기", "notification");

    static final String ID = "{id}";

    private final AgentRole role;
    private final String path;
    private final String label;
    private final String icon;

    /** 같은 일을 하는 화면 중 그 역할의 것. 여러 역할이 함께 쓰는 도구가 고른다 */
    public static AgentRoute forRole(AgentRole role, AgentRoute... candidates) {
        return Arrays.stream(candidates).filter(r -> r.role == role).findFirst()
                .orElseThrow(() -> new IllegalStateException(role + "의 화면이 없습니다: " + Arrays.toString(candidates)));
    }

    public boolean needsId() {
        return path.contains(ID);
    }
}
