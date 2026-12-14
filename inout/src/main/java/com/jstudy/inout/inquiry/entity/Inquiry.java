package com.jstudy.inout.inquiry.entity;

import java.util.List;
import java.util.ArrayList;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.entity.BaseTimeEntity;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.AccessLevel;

@Entity
@Getter
@Table(name = "inquiries")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Builder
@AllArgsConstructor
public class Inquiry extends BaseTimeEntity { 

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "inquiry_id")
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false)
    private String content;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User author;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", length = 10, nullable = false)
    @Builder.Default
    private InquiryTargetType targetType = InquiryTargetType.ADMIN;

    /** 본사가 열어 봤는지. 답변했는지와는 다르다 (답변은 InquiryComment.answer) */
    @Column(nullable = false)
    @Builder.Default
    private boolean isRead = false;

    @Column(length = 255)
    private String originalFileName; 

    @Column(length = 255)
    private String savedFilePath;

    @Column(length = 50)
    private String aiCategory;

    @Column(columnDefinition = "TEXT")
    private String aiDraftAnswer;

    @OneToMany(mappedBy = "inquiry", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<InquiryComment> comments = new ArrayList<>();

    /**
     * 이 문의에 답할 사람인지: 본사 문의는 본사, 점주 문의는 작성자와 같은 매장의 점주. 자기가 쓴 문의는 아니다.
     * @param ownerStoreId 점주일 때만 그 매장 번호, 점주가 아니면 null
     */
    public boolean isReceivedBy(Long userId, boolean hq, Long ownerStoreId) {
        if (author.getId().equals(userId)) {
            return false;
        }
        return targetType == InquiryTargetType.ADMIN ? hq
                : ownerStoreId != null && author.getStore() != null && ownerStoreId.equals(author.getStore().getId());
    }

    public void markAsRead() {
        this.isRead = true;
    }

    public void updateAiAnalysis(String category, String draftAnswer) {
        this.aiCategory = category;
        this.aiDraftAnswer = draftAnswer;
    }
}