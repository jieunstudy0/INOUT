package com.jstudy.inout.stock.entity;

import com.jstudy.inout.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 협력사 — 본사가 상품을 사 오는 곳.
 * 본사 구매 발주(AI 발주 초안)는 협력사별로 나뉘고, 입고까지 걸리는 날(leadTimeDays)로
 * 발주 수량(그동안 나갈 양)과 입고 예정일을 계산한다.
 * 예전에는 협력사가 "(주)본사지정협력사" 하나, 입고 예정일은 승인일 + 3일로 고정이었고 수량 계산은 7일을 썼다.
 */
@Entity
@Table(name = "vendor")
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Vendor extends BaseTimeEntity {

    /** 협력사가 정해지지 않은 상품의 기본값 */
    public static final String DEFAULT_NAME = "(주)본사지정협력사";
    public static final String DEFAULT_PHONE = "02-0000-0000";
    public static final int DEFAULT_LEAD_TIME_DAYS = 7;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "vendor_id")
    private Long id;

    @Column(nullable = false, unique = true, length = 60)
    private String name;

    @Column(length = 30)
    private String phone;

    /** 발주 후 본사 창고에 도착하기까지 걸리는 날 (공장은 만들어 보내기까지 걸리는 날) */
    @Column(name = "lead_time_days", nullable = false)
    private Integer leadTimeDays;

    /** 입고처 종류. 예전 행은 비어 있고 협력사로 본다. MySQL ENUM이 아니라 VARCHAR */
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "vendor_type", length = 20)
    private VendorType type;

    public VendorType getType() {
        return type == null ? VendorType.SUPPLIER : type;
    }

    /** 생산 중단을 시작한 때 (자체 공장만). 비어 있으면 정상 가동 */
    @Column(name = "paused_at")
    private java.time.LocalDateTime pausedAt;

    @Column(name = "pause_reason", length = 200)
    private String pauseReason;

    /** 다시 시작할 예정일 (모르면 비움). 날짜가 지나도 저절로 재개하지 않는다 — 공장에 확인하고 [생산 재개]를 누른다 */
    @Column(name = "resume_date")
    private java.time.LocalDate resumeDate;

    /** 생산 중단 중인 공장인가. 중단 중에는 새 요청의 기본 공급처가 주 협력사로 바뀐다 */
    public boolean isPaused() {
        return pausedAt != null;
    }

    public void pause(String reason, java.time.LocalDate resumeDate, java.time.LocalDateTime at) {
        this.pausedAt = at;
        this.pauseReason = reason;
        this.resumeDate = resumeDate;
    }

    public void resume() {
        this.pausedAt = null;
        this.pauseReason = null;
        this.resumeDate = null;
    }

    /** 이름·연락처·걸리는 날을 고친다 (종류는 바꾸지 않는다 — 연결된 상품과 지난 요청의 뜻이 달라진다) */
    public void updateInfo(String name, String phone, Integer leadTimeDays) {
        this.name = name;
        this.phone = phone;
        this.leadTimeDays = leadTimeDays;
    }

    /** 자체 공장인가 (생산 요청을 받는 곳) */
    public boolean isFactory() {
        return getType() == VendorType.FACTORY;
    }

    public static boolean isFactory(Vendor vendor) {
        return vendor != null && vendor.isFactory();
    }

    /** 협력사가 없으면(null) 기본 리드타임 */
    public static int leadTimeOf(Vendor vendor) {
        return vendor == null || vendor.getLeadTimeDays() == null || vendor.getLeadTimeDays() <= 0
                ? DEFAULT_LEAD_TIME_DAYS : vendor.getLeadTimeDays();
    }

    public static String nameOf(Vendor vendor) {
        return vendor == null ? DEFAULT_NAME : vendor.getName();
    }

    public static String phoneOf(Vendor vendor) {
        return vendor == null || vendor.getPhone() == null ? DEFAULT_PHONE : vendor.getPhone();
    }
}
