package com.jstudy.inout.common.config;

import com.jstudy.inout.inquiry.repository.InquiryCommentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * '답변인지'를 저장하기 전에 쓴 문의 댓글을 채운다 (InquiryComment.answer).
 * 그때의 권한은 남아 있지 않으므로 지금 권한으로 본다. 비어 있는 댓글만 고치므로 여러 번 실행해도 결과가 같다.
 */
@Slf4j
@Component
@Order(58)
@RequiredArgsConstructor
public class InquiryAnswerBackfillRunner implements ApplicationRunner {

    private final InquiryCommentRepository commentRepository;

    @Override
    public void run(ApplicationArguments args) {
        try {
            int count = commentRepository.markOldAnswers() + commentRepository.markRestAsNotAnswer();
            if (count > 0) {
                log.info("[문의] 예전 댓글 {}건에 답변 여부를 채웠습니다.", count);
            }
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(슬라이스 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[문의] 답변 여부 채우기 스킵: {}", e.getMessage());
        }
    }
}
