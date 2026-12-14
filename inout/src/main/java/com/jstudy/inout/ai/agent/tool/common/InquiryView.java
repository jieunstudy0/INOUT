package com.jstudy.inout.ai.agent.tool.common;

import com.jstudy.inout.inquiry.dto.InquiryDetailResponse;
import com.jstudy.inout.inquiry.dto.InquiryListResponse;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;

/** 문의를 AI에 보낼 모양. 제목·본문·댓글은 사람이 쓴 글이라 userContent로 이름을 나눈다. 이메일과 첨부파일 경로는 넣지 않는다 */
public final class InquiryView {

    private InquiryView() {
    }

    public record Row(Long inquiryId, String userContent, String author, String storeName, boolean answered, LocalDateTime createdAt) {
    }

    public record Rows(long totalCount, List<Row> inquiries) {
    }

    record Comment(String by, LocalDateTime at, String userContent) {
    }

    public record Detail(Long inquiryId, String author, LocalDateTime createdAt, boolean answered, String userContent, List<Comment> comments) {
    }

    public static Rows rows(Page<InquiryListResponse> page) {
        return new Rows(page.getTotalElements(), page.getContent().stream().map(i -> new Row(i.getInquiryId(), i.getTitle(),
                i.getAuthorName(), i.getStoreName(), i.isAnswered(), i.getCreatedAt())).toList());
    }

    public static Detail detail(InquiryDetailResponse i) {
        return new Detail(i.getInquiryId(), i.getAuthorName(), i.getCreatedAt(), i.isAnswered(), i.getTitle() + "\n" + i.getContent(),
                i.getComments().stream().map(c -> new Comment(c.getAuthorName(), c.getCreatedAt(), c.getContent())).toList());
    }
}
