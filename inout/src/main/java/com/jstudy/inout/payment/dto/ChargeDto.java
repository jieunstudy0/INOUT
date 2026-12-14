package com.jstudy.inout.payment.dto;

import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.payment.entity.ChargeRequest;
import com.jstudy.inout.payment.entity.ChargeStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

public class ChargeDto {

    @Getter
    @NoArgsConstructor
    @lombok.Setter
    public static class Request {
        private Long amount; 
        /** 충전이 필요한 이유 (필수, 500자 이하) */
        private String reason;
        /** 직원의 예치금 충전 요청에서 시작했으면 그 요청 ID (없으면 null) */
        private Long changeRequestId;
    }

    @Getter
    @NoArgsConstructor
    @lombok.Setter
    public static class RejectRequest {
        private String reason; 
    }

    @Getter
    @Builder
    public static class Response {
        private Long id;
        private String requestUserName;
        private String storeName;
        private Long amount;
        private ChargeStatus status;
        private LocalDateTime requestDate;
        private LocalDateTime processDate;
        private String processorName;
        private String rejectReason;
        private String reason;
        private Long changeRequestId;
        /** 본사가 실제로 승인한 금액 (조정했으면 신청 금액과 다르다) */
        private Long approvedAmount;
        private String adjustReason;

        public static Response from(ChargeRequest entity) {
            String processorName = entity.getProcessor() != null
                    ? entity.getProcessor().getName() : null;

            return Response.builder()
                    .id(entity.getId())
                    .requestUserName(UserDisplayNames.displayName(entity.getRequestUser()))
                    .storeName(UserDisplayNames.storeNameOr(entity.getRequestUser(), "미지정"))
                    .amount(entity.getAmount())
                    .status(entity.getStatus())
                    .requestDate(entity.getRequestDate())
                    .processDate(entity.getProcessDate())
                    .processorName(processorName)
                    .rejectReason(entity.getRejectReason())
                    .reason(entity.getReason())
                    .changeRequestId(entity.getChangeRequestId())
                    .approvedAmount(entity.getApprovedAmount())
                    .adjustReason(entity.getAdjustReason())
                    .build();
        }
    }

    /** 본사 충전 신청 상세 */
    @Getter
    @Builder
    public static class Detail {
        private Response charge;
        /** 그 매장의 지금 예치금 잔액 (매장이 없으면 null) */
        private Long currentBalance;
        /** 승인 금액 상한 — 화면 입력 검사에 쓴다 */
        private Long maxApprovedAmount;
        /** 같은 매장의 최근 충전 신청 (이 신청 제외, 최대 5건) */
        private java.util.List<Response> recentCharges;
    }

    /** 승인 요청: approvedAmount가 없으면 신청 금액 그대로. 다르면 adjustReason 필수 */
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ApproveRequest {
        private Long approvedAmount;
        @jakarta.validation.constraints.Size(max = 500, message = "조정 사유는 500자 이하로 입력해 주세요.")
        private String adjustReason;
    }
}