package com.jstudy.inout.inquiry.repository;

import com.jstudy.inout.inquiry.entity.InquiryComment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface InquiryCommentRepository extends JpaRepository<InquiryComment, Long> {

    /** 답변 여부가 비어 있는 예전 댓글 중, 받은 쪽(본사 문의는 본사, 점주 문의는 점주)이 남의 문의에 쓴 것 */
    @Modifying
    @Transactional
    @Query("""
            UPDATE InquiryComment c SET c.answer = true
            WHERE c.answer IS NULL
              AND c.author.id <> (SELECT i.author.id FROM Inquiry i WHERE i.id = c.inquiry.id)
              AND EXISTS (SELECT 1 FROM UserRole ur JOIN ur.role r WHERE ur.user.id = c.author.id
                          AND r.roleName = (SELECT CASE WHEN i.targetType = 'ADMIN' THEN 'ROLE_ADMIN' ELSE 'ROLE_OWNER' END
                                            FROM Inquiry i WHERE i.id = c.inquiry.id))
            """)
    int markOldAnswers();

    @Modifying
    @Transactional
    @Query("UPDATE InquiryComment c SET c.answer = false WHERE c.answer IS NULL")
    int markRestAsNotAnswer();
}
