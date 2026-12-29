package com.jstudy.inout.inquiry.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.inquiry.dto.InquiryCreateRequest;
import com.jstudy.inout.inquiry.dto.InquiryDetailResponse;
import com.jstudy.inout.inquiry.entity.Inquiry;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import com.jstudy.inout.inquiry.repository.InquiryRepository;

@ExtendWith(MockitoExtension.class)
class InquiryServiceTest {

    @InjectMocks
    private InquiryService inquiryService;

    @Mock private InquiryRepository inquiryRepository;
    @Mock private UserRepository userRepository;

    @Test
    @DisplayName("문의 상세 조회 - 관리자가 최초 조회하면 읽음(isRead) 처리된다")
    void getInquiryDetail_Admin_MarkAsRead() {
        // given
        User author = User.builder().id(1L).build();
        Inquiry inquiry = Inquiry.builder().id(100L).author(author).isRead(false).build(); 

        given(inquiryRepository.findById(100L)).willReturn(Optional.of(inquiry));

        // when 
        InquiryDetailResponse response = inquiryService.getInquiryDetail(100L, 99L, true);

        // then
        assertThat(inquiry.isRead()).isTrue();
        assertThat(response.isAnswered()).isFalse();   // 열어 본 것은 답변이 아니다
    }

    @Test
    @DisplayName("문의 상세 조회 실패 - 직원이 다른 사람의 글을 조회하면 권한 에러 발생")
    void getInquiryDetail_Fail_Forbidden() {
        // given
        User author = User.builder().id(1L).build(); 
        Inquiry inquiry = Inquiry.builder().id(100L).author(author).build();

        given(inquiryRepository.findById(100L)).willReturn(Optional.of(inquiry));

        // when & then 
        assertThatThrownBy(() -> inquiryService.getInquiryDetail(100L, 2L, false))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("조회 권한이 없습니다.");
    }

    @Test
    @DisplayName("AI 답변 초안은 답할 사람에게만 보낸다: 점주 문의는 같은 매장 점주만, 본사 문의는 본사만. 질문한 사람과 본사 문의를 보는 점주에게는 빠진다")
    void aiDraftOnlyForReceiver() {
        User author = User.builder().id(1L).store(Store.builder().id(10L).name("연남점").address("서울").build()).build();
        for (InquiryTargetType target : InquiryTargetType.values()) {
            given(inquiryRepository.findById(100L)).willReturn(Optional.of(
                    Inquiry.builder().id(100L).author(author).targetType(target).aiCategory("기타").aiDraftAnswer("초안").build()));
            boolean toOwner = target == InquiryTargetType.OWNER;

            assertThat(inquiryService.getInquiryDetail(100L, 1L, false).getAiDraftAnswer()).isNull();
            assertThat(inquiryService.getInquiryDetail(100L, 5L, false, 10L).getAiDraftAnswer()).isEqualTo(toOwner ? "초안" : null);
            assertThat(inquiryService.getInquiryDetail(100L, 5L, false, 10L).isCanAnswer()).isEqualTo(toOwner);
            assertThat(inquiryService.getInquiryDetail(100L, 99L, true).getAiDraftAnswer()).isEqualTo(toOwner ? null : "초안");
        }
    }

    @Test
    @DisplayName("내가 쓴 글인지 함께 알려 준다: 작성자에게만 true, 같은 매장 점주와 본사에게는 false")
    void mineOnlyForAuthor() {
        User author = User.builder().id(1L).store(Store.builder().id(10L).name("연남점").address("서울").build()).build();
        given(inquiryRepository.findById(100L)).willReturn(Optional.of(Inquiry.builder().id(100L).author(author).build()));

        assertThat(inquiryService.getInquiryDetail(100L, 1L, false, 10L).isMine()).isTrue();
        assertThat(inquiryService.getInquiryDetail(100L, 5L, false, 10L).isMine()).isFalse();
        assertThat(inquiryService.getInquiryDetail(100L, 99L, true).isMine()).isFalse();
    }

    @Test
    @DisplayName("첨부파일은 글을 볼 수 있는 사람이 받는다: 작성자, 같은 매장 점주, 본사. 다른 매장 점주와 다른 직원은 막는다")
    void fileForReader(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("saved.txt"), "내용");
        ReflectionTestUtils.setField(inquiryService, "uploadDir", dir.toString());
        User author = User.builder().id(1L).store(Store.builder().id(10L).name("연남점").address("서울").build()).build();
        given(inquiryRepository.findById(100L)).willReturn(Optional.of(Inquiry.builder().id(100L).author(author)
                .targetType(InquiryTargetType.OWNER).originalFileName("영수증.txt").savedFilePath("saved.txt").build()));

        assertThat(inquiryService.getInquiryFileResource(100L, 1L, false, null).originalFileName()).isEqualTo("영수증.txt");
        assertThat(inquiryService.getInquiryFileResource(100L, 5L, false, 10L).resource().exists()).isTrue();
        assertThat(inquiryService.getInquiryFileResource(100L, 99L, true, null).resource().exists()).isTrue();

        assertThatThrownBy(() -> inquiryService.getInquiryFileResource(100L, 6L, false, 11L)).hasMessageContaining("다운로드 권한이 없습니다.");
        assertThatThrownBy(() -> inquiryService.getInquiryFileResource(100L, 2L, false, null)).hasMessageContaining("다운로드 권한이 없습니다.");
    }

    @Test
    @DisplayName("문의를 지우면 첨부파일도 지운다. 단, 글 삭제가 확정(커밋)된 뒤에만 지우고, 파일을 못 지워도 오류를 내지 않는다")
    void deleteFileAfterCommit(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("saved.txt"), "내용");
        Path other = Files.writeString(dir.resolve("other.txt"), "다른 문의의 파일");
        ReflectionTestUtils.setField(inquiryService, "uploadDir", dir.toString());
        given(inquiryRepository.findById(100L)).willReturn(Optional.of(Inquiry.builder().id(100L).author(User.builder().id(1L).build())
                .originalFileName("영수증.txt").savedFilePath("/uploads/inquiries/saved.txt").build()));

        TransactionSynchronizationManager.initSynchronization();
        try {
            assertThatThrownBy(() -> inquiryService.deleteInquiry(100L, 2L)).isInstanceOf(InoutException.class);
            assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();   // 남의 문의는 파일도 그대로

            inquiryService.deleteInquiry(100L, 1L);
            assertThat(file).exists();   // 아직 확정 전이라 취소(롤백)되면 파일이 남아야 한다

            TransactionSynchronizationUtils.triggerAfterCommit();
            assertThat(file).doesNotExist();
            assertThat(other).exists();

            Files.createDirectory(file);
            Files.writeString(file.resolve("x"), "비어 있지 않은 폴더라 지울 수 없다");
            TransactionSynchronizationUtils.triggerAfterCommit();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
