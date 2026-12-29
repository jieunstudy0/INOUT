package com.jstudy.inout.notification.entity;

import java.util.Arrays;
import java.util.List;

/**
 * 알림 목록의 탭. 알림을 눌렀을 때 가는 화면이 속한 메뉴로 나눈다.
 * 종류(NotificationType)로 나누지 않는 이유: 수정 요청 알림 한 종류가 예치금 충전 요청·수령 확인 안내에도 쓰인다.
 * 탭 이름은 화면(메뉴 이름이 역할마다 다름)에서 정한다.
 */
public enum NotificationMenu {
    /** 매장 재고와 실사 */
    STOCK("stock-counts", "stock-use", "store-stocks"),
    /** 발주·배송·수령 확인 */
    ORDER("orders", "deliveries", "receipts"),
    /** 수정 요청 (배송 이상 신고와 그 환불 포함) */
    REQUEST("requests"),
    DEPOSIT("deposit"),
    /** 연차·근로계약서·가입 승인 */
    PEOPLE("leaves", "contracts", "signups");

    private static final List<String> ROLE_PATHS = List.of("/emp/", "/owner/", "/admin/");

    private final List<String> screens;

    NotificationMenu(String... screens) {
        this.screens = List.of(screens);
    }

    /** 링크가 속한 메뉴. 링크가 없거나 어느 메뉴도 아니면 null ([전체]에만 나온다) */
    public static NotificationMenu of(String linkUrl) {
        if (linkUrl == null) return null;
        return Arrays.stream(values()).filter(m -> m.linkPrefixes().stream().anyMatch(linkUrl::startsWith)).findFirst().orElse(null);
    }

    /** 이 메뉴 화면의 주소 앞부분. 예: /emp/orders, /owner/orders, /admin/orders, … */
    public List<String> linkPrefixes() {
        return screens.stream().flatMap(s -> ROLE_PATHS.stream().map(r -> r + s)).toList();
    }
}
