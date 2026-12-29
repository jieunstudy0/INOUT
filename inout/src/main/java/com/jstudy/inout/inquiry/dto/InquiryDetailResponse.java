package com.jstudy.inout.inquiry.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.inquiry.entity.Inquiry;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class InquiryDetailResponse {

    private Long inquiryId;
    private String title;
    private String content;
    private String authorName;
    private Long authorId;
    /** 보는 사람이 쓴 글인지. 글 삭제 버튼은 이 값으로 보여 준다 (로그인 토큰에는 회원 번호가 없어 화면에서 비교할 수 없다) */
    private boolean mine;
    /** 문의를 받은 쪽이 답변했는지 */
    private boolean answered;
    private String originalFileName;
    private String savedFilePath;
    /** 보는 사람이 이 문의에 답할 사람인지. AI 분류와 초안은 이 사람에게만 보낸다 (질문한 사람이 답변 전에 초안을 보지 않게) */
    private boolean canAnswer;
    private String aiCategory;
    private String aiDraftAnswer;
    private String targetType;
    private String writerRole;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<CommentResponse> comments;

    public static InquiryDetailResponse from(Inquiry inquiry, boolean canAnswer, boolean mine) {
        List<CommentResponse> commentResponses = inquiry.getComments().stream()
                .map(CommentResponse::from)
                .collect(Collectors.toList());

        return InquiryDetailResponse.builder()
                .inquiryId(inquiry.getId())
                .title(inquiry.getTitle())
                .content(inquiry.getContent())
                .authorName(UserDisplayNames.displayName(inquiry.getAuthor()))
                .authorId(inquiry.getAuthor() != null ? inquiry.getAuthor().getId() : null)
                .mine(mine)
                .answered(inquiry.getComments().stream().anyMatch(c -> Boolean.TRUE.equals(c.getAnswer())))
                .originalFileName(inquiry.getOriginalFileName())
                .savedFilePath(inquiry.getSavedFilePath())
                .canAnswer(canAnswer)
                .aiCategory(canAnswer ? inquiry.getAiCategory() : null)
                .aiDraftAnswer(canAnswer ? inquiry.getAiDraftAnswer() : null)
                .targetType(inquiry.getTargetType() != null ? inquiry.getTargetType().name() : "ADMIN")
                .writerRole(InquiryWriterRole.of(inquiry))
                .createdAt(inquiry.getCreatedAt())
                .updatedAt(inquiry.getUpdatedAt())
                .comments(commentResponses)
                .build();
    }
}