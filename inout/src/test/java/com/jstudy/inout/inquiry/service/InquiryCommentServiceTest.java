package com.jstudy.inout.inquiry.service;

import static org.mockito.Mockito.lenient;

import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.inquiry.dto.CommentCreateRequest;
import com.jstudy.inout.inquiry.entity.Inquiry;
import com.jstudy.inout.inquiry.entity.InquiryComment;
import com.jstudy.inout.inquiry.repository.InquiryCommentRepository;
import com.jstudy.inout.inquiry.repository.InquiryRepository;

@ExtendWith(MockitoExtension.class)
class InquiryCommentServiceTest {

    @InjectMocks
    private InquiryCommentService inquiryCommentService;

    @Mock private InquiryCommentRepository commentRepository;
    @Mock private InquiryRepository inquiryRepository;
    @Mock private UserRepository userRepository;

    @Test
    @DisplayName("댓글 작성 성공 - 일반 댓글 (parentId가 null)")
    void createComment_Success_Root() {
        // given
    	CommentCreateRequest request = CommentCreateRequest.builder()
    	        .content("첫 댓글입니다.")
    	        .parentId(null)
    	        .build();
        User user = User.builder().id(1L).build();
        Inquiry inquiry = Inquiry.builder().id(1L).author(user).build();
        InquiryComment savedComment = InquiryComment.builder().id(100L).build();

        given(inquiryRepository.findById(1L)).willReturn(Optional.of(inquiry));
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        given(commentRepository.save(any(InquiryComment.class))).willReturn(savedComment);

        // when
        Long commentId = inquiryCommentService.createComment(1L, 1L, request);

        // then
        assertThat(commentId).isEqualTo(100L);
        verify(commentRepository).save(any(InquiryComment.class));
    }

    @Test
    @DisplayName("답댓글 작성 실패 - 대댓글에 다시 대댓글을 달려고 하면 에러 발생")
    void createComment_Fail_InvalidDepth() {
        // given
    	CommentCreateRequest request = CommentCreateRequest.builder()
    	        .content("대댓글의 대댓글")
    	        .parentId(10L)
    	        .build(); 
        User user = User.builder().id(1L).build();
        Inquiry inquiry = Inquiry.builder().id(1L).author(user).build();
        
        InquiryComment rootComment = InquiryComment.builder().id(5L).build();
        InquiryComment parentComment = InquiryComment.builder().id(10L).parent(rootComment).build(); 

        given(inquiryRepository.findById(1L)).willReturn(Optional.of(inquiry));
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        given(commentRepository.findById(10L)).willReturn(Optional.of(parentComment));

        // when & then
        assertThatThrownBy(() -> inquiryCommentService.createComment(1L, 1L, request))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("답댓글에는 답댓글을 달 수 없습니다.");
    }

    @Test
    @DisplayName("댓글 삭제 실패 - 본인이 작성한 댓글이 아니면 권한 에러 발생")
    void deleteComment_Fail_Forbidden() {
        // given
        User author = User.builder().id(2L).build();
        InquiryComment comment = InquiryComment.builder().id(10L).author(author).build();

        given(commentRepository.findById(10L)).willReturn(Optional.of(comment));

        // when & then 
        assertThatThrownBy(() -> inquiryCommentService.deleteComment(10L, 1L))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("본인이 작성한 댓글만 삭제할 수 있습니다.");
    }

    @Test
    @DisplayName("답변으로 치는 댓글: 본사 문의는 본사, 점주 문의는 그 매장 점주가 쓴 것. 질문한 사람이 쓴 글은 아니다")
    void createComment_answerOnlyFromReceiver() {
        Store store = Store.builder().id(1L).build();
        User emp = person(1L, store, "ROLE_EMPLOYEE");
        User owner = person(2L, store, "ROLE_OWNER");
        User hq = person(3L, null, "ROLE_ADMIN");

        assertThat(write(emp, InquiryTargetType.ADMIN, hq)).isTrue();
        assertThat(write(emp, InquiryTargetType.ADMIN, emp)).isFalse();
        assertThat(write(emp, InquiryTargetType.ADMIN, owner)).isFalse();
        assertThat(write(owner, InquiryTargetType.ADMIN, owner)).isFalse();
        assertThat(write(emp, InquiryTargetType.OWNER, owner)).isTrue();
        assertThat(write(emp, InquiryTargetType.OWNER, emp)).isFalse();
    }

    @Test
    @DisplayName("댓글 작성 실패 - 문의를 볼 수 없는 사람(다른 직원, 다른 매장 점주)은 쓸 수 없다")
    void createComment_Fail_notVisible() {
        Store store = Store.builder().id(1L).build();
        User emp = person(1L, store, "ROLE_EMPLOYEE");

        assertThatThrownBy(() -> write(emp, InquiryTargetType.OWNER, person(4L, store, "ROLE_EMPLOYEE")))
                .isInstanceOf(InoutException.class).hasMessageContaining("이 문의에 글을 쓸 수 없습니다.");
        assertThatThrownBy(() -> write(emp, InquiryTargetType.OWNER, person(5L, Store.builder().id(2L).build(), "ROLE_OWNER")))
                .isInstanceOf(InoutException.class).hasMessageContaining("이 문의에 글을 쓸 수 없습니다.");
    }

    private Boolean write(User asker, InquiryTargetType target, User writer) {
        given(inquiryRepository.findById(1L)).willReturn(Optional.of(Inquiry.builder().id(1L).author(asker).targetType(target).build()));
        given(userRepository.findById(writer.getId())).willReturn(Optional.of(writer));
        AtomicReference<InquiryComment> saved = new AtomicReference<>();
        lenient().when(commentRepository.save(any(InquiryComment.class))).thenAnswer(inv -> {
            saved.set(inv.getArgument(0));
            return saved.get();
        });
        inquiryCommentService.createComment(1L, writer.getId(), CommentCreateRequest.builder().content("내용").build());
        return saved.get().getAnswer();
    }

    private static User person(Long id, Store store, String roleName) {
        return User.builder().id(id).store(store)
                .userRoles(List.of(UserRole.builder().role(Role.builder().roleName(roleName).build()).build())).build();
    }
}
