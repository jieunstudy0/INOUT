package com.jstudy.inout.inquiry.dto;

import java.time.LocalDateTime;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.inquiry.entity.Inquiry;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class InquiryListResponse {

    private Long inquiryId;
    private String title;
    private String authorName;
    private String storeName;
    private boolean isRead;
    /** 문의를 받은 쪽이 답변했는지 */
    private boolean answered;
    private String aiCategory;
    private boolean hasAiDraft;
    private String targetType;
    private String writerRole;
    private LocalDateTime createdAt;

    public static InquiryListResponse from(Inquiry inquiry, boolean answered) {
        return InquiryListResponse.builder()
                .inquiryId(inquiry.getId())
                .title(inquiry.getTitle())
                .authorName(UserDisplayNames.displayName(inquiry.getAuthor()))
                .storeName(UserDisplayNames.storeName(inquiry.getAuthor()))
                .isRead(inquiry.isRead())
                .answered(answered)
                .aiCategory(inquiry.getAiCategory())
                .hasAiDraft(inquiry.getAiDraftAnswer() != null && !inquiry.getAiDraftAnswer().isBlank())
                .targetType(inquiry.getTargetType() != null ? inquiry.getTargetType().name() : "ADMIN")
                .writerRole(InquiryWriterRole.of(inquiry))
                .createdAt(inquiry.getCreatedAt())
                .build();
    }
}