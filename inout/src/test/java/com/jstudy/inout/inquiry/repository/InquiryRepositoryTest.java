package com.jstudy.inout.inquiry.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import com.jstudy.inout.common.config.JpaAuditConfig;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.util.SearchKeyword;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import java.util.function.BiFunction;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.inquiry.entity.Inquiry;
import com.jstudy.inout.inquiry.entity.InquiryComment;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;

@DataJpaTest
@ActiveProfiles("jpa-slice")
@Import(JpaAuditConfig.class)
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class InquiryRepositoryTest {

    @Autowired private InquiryRepository inquiryRepository;
    @Autowired private InquiryCommentRepository commentRepository;
    @Autowired private TestEntityManager em;

    private User testUser1;
    private User testUser2;
    private Inquiry inquiry1; // user1 작성, 안 읽음
    private Inquiry inquiry2; // user1 작성, 읽음
    private Inquiry inquiry3; // user2 작성, 안 읽음

    @BeforeEach
    void setUp() {
        em.getEntityManager().createNativeQuery("""
                CREATE TABLE IF NOT EXISTS "inquiries" (
                    "inquiry_id" BIGINT AUTO_INCREMENT PRIMARY KEY,
                    "title" VARCHAR(200) NOT NULL,
                    "content" CLOB NOT NULL,
                    "user_id" BIGINT NOT NULL,
                    "is_read" BOOLEAN NOT NULL,
                    "target_type" VARCHAR(10) NOT NULL,
                    "original_file_name" VARCHAR(255),
                    "saved_file_path" VARCHAR(255),
                    "ai_category" VARCHAR(50),
                    "ai_draft_answer" CLOB,
                    "created_at" TIMESTAMP,
                    "updated_at" TIMESTAMP
                )
                """).executeUpdate();
        em.getEntityManager().createNativeQuery("""
                CREATE TABLE IF NOT EXISTS "inquiry_comments" (
                    "comment_id" BIGINT AUTO_INCREMENT PRIMARY KEY,
                    "content" CLOB NOT NULL,
                    "inquiry_id" BIGINT NOT NULL,
                    "user_id" BIGINT NOT NULL,
                    "parent_id" BIGINT,
                    "is_answer" BOOLEAN,
                    "created_at" TIMESTAMP,
                    "updated_at" TIMESTAMP
                )
                """).executeUpdate();

        testUser1 = User.builder()
                .email("user1@test.com")
                .password("pwd1")
                .name("유저1")
                .phone("010-1111-1111")
                .birthday(LocalDate.of(1990, 1, 1))
                .build();
        testUser2 = User.builder()
                .email("user2@test.com")
                .password("pwd2")
                .name("유저2")
                .phone("010-2222-2222")
                .birthday(LocalDate.of(1991, 2, 2))
                .build();
        em.persist(testUser1);
        em.persist(testUser2);

        inquiry1 = Inquiry.builder().title("질문1").content("내용1").author(testUser1).isRead(false).build();
        inquiry2 = Inquiry.builder().title("질문2").content("내용2").author(testUser1).isRead(true).build();
        inquiry3 = Inquiry.builder().title("질문3").content("내용3").author(testUser2).isRead(false).build();
        
        inquiryRepository.saveAll(List.of(inquiry1, inquiry2, inquiry3));

        em.flush();
        em.clear();
    }

    @Test
    @DisplayName("AI 초안 만들 문의: 초안이 있거나 이미 답한 것은 빼고 오래된 것부터. 작성자와 역할은 함께 읽어 두어 트랜잭션 밖에서도 쓸 수 있다")
    void toDraft() {
        em.persist(Inquiry.builder().title("초안 있음").content("내용").author(testUser1).aiDraftAnswer("초안").build());
        comment(inquiry2, testUser2, true);
        Role role = em.persist(Role.builder().roleName("ROLE_OWNER").build());
        em.persist(UserRole.builder().user(em.find(User.class, testUser1.getId())).role(role).build());
        em.flush();
        em.clear();

        assertThat(inquiryRepository.findIdsToDraft(PageRequest.of(0, 10))).containsExactly(inquiry1.getId(), inquiry3.getId());

        Inquiry loaded = inquiryRepository.findToDraft(inquiry1.getId()).orElseThrow();
        em.clear();   // 연결이 끊긴 뒤에도 읽힌다
        assertThat(loaded.getAuthor().getName()).isEqualTo("유저1");
        assertThat(loaded.getAuthor().getUserRoles()).extracting(ur -> ur.getRole().getRoleName()).containsExactly("ROLE_OWNER");
    }

    @Test
    @DisplayName("본사의 답변 대기: 열어 보기만 한 문의는 남고 답변이 달려야 빠진다. 질문한 사람이 덧붙인 글은 답변이 아니고, 점주에게 보낸 문의는 세지 않는다")
    void waiting_untilAnswered() {
        Inquiry draft = em.persist(Inquiry.builder().title("초안 있음").content("내용").author(testUser1).aiDraftAnswer("초안").build());
        Inquiry answered = em.persist(Inquiry.builder().title("답한 문의").content("내용").author(testUser1).isRead(true).aiDraftAnswer("초안").build());
        em.persist(Inquiry.builder().title("점주에게").content("내용").author(testUser1).targetType(InquiryTargetType.OWNER).aiDraftAnswer("초안").build());
        comment(answered, testUser2, true);
        comment(inquiry1, testUser1, false);   // 질문한 사람이 덧붙임
        em.flush();
        em.clear();

        assertThat(inquiryRepository.countWaitingForHq()).isEqualTo(4);   // 질문1, 질문2(열어 봄), 질문3, 초안 있음
        assertThat(inquiryRepository.countWaitingForHqWithAiDraft()).isEqualTo(1);
        assertThat(inquiryRepository.findWaitingForHq(null, null, PageRequest.of(0, 10)).getContent()).extracting(Inquiry::getId)
                .containsExactly(inquiry1.getId(), inquiry2.getId(), inquiry3.getId(), draft.getId());
        assertThat(inquiryRepository.findWaitingForHq(null, null, PageRequest.of(0, 1)).getTotalElements()).isEqualTo(4);
        assertThat(inquiryRepository.findAnsweredIds(List.of(inquiry1.getId(), answered.getId()))).containsExactly(answered.getId());
    }

    @Test
    @DisplayName("답변 여부가 비어 있는 예전 댓글: 받은 쪽이 남의 문의에 쓴 것만 답변으로 채우고, 이미 정해진 값은 그대로 둔다")
    void fillOldAnswers() {
        Store store = em.persist(Store.builder().name("합정점").address("서울").build());
        User emp = writer("직원", store, "ROLE_EMPLOYEE");
        User owner = writer("점주", store, "ROLE_OWNER");
        User hq = writer("본사", null, "ROLE_ADMIN");
        Inquiry toHq = em.persist(Inquiry.builder().title("본사에").content("내용").author(owner).build());
        Inquiry toOwner = em.persist(Inquiry.builder().title("점주에").content("내용").author(emp).targetType(InquiryTargetType.OWNER).build());
        InquiryComment byHq = comment(toHq, hq, null);
        InquiryComment byAsker = comment(toHq, owner, null);
        InquiryComment byOwner = comment(toOwner, owner, null);
        InquiryComment hqOnOwners = comment(toOwner, hq, null);
        InquiryComment decided = comment(toHq, hq, false);
        em.flush();

        assertThat(commentRepository.markOldAnswers()).isEqualTo(2);
        assertThat(commentRepository.markRestAsNotAnswer()).isEqualTo(2);
        em.clear();

        assertThat(List.of(byHq, byAsker, byOwner, hqOnOwners, decided))
                .extracting(c -> em.find(InquiryComment.class, c.getId()).getAnswer())
                .containsExactly(true, false, true, false, false);
    }

    private InquiryComment comment(Inquiry inquiry, User author, Boolean answer) {
        return em.persist(InquiryComment.builder().inquiry(inquiry).author(author).content("댓글").answer(answer).build());
    }

    @Test
    @DisplayName("문의 검색: 번호·제목·작성자·매장으로 찾고 전체 건수도 같다. 검색해도 볼 수 있는 범위(본인·우리 매장·작성자 역할)는 넓어지지 않는다")
    void search_keepsScope() {
        Store hapjeong = em.persist(Store.builder().name("합정점").address("서울").build());
        Store yeonnam = em.persist(Store.builder().name("연남점").address("서울").build());
        User kim = writer("김하늘", hapjeong, "ROLE_EMPLOYEE");
        User lee = writer("이바다", yeonnam, "ROLE_EMPLOYEE");
        User boss = writer("박점주", hapjeong, "ROLE_OWNER");
        Long oven = ask(kim, "오븐 고장");
        Long cup = ask(kim, "컵 100% 환불");
        Long oven2 = ask(lee, "오븐 청소");
        Long ownerOven = ask(boss, "오븐 교체");
        em.flush();
        em.clear();

        // 직원: 내가 쓴 것만
        assertFound((k, p) -> inquiryRepository.findByAuthorIdAndTargetType(kim.getId(), InquiryTargetType.ADMIN, k.id(), k.pattern(), p), "오븐", oven);
        assertFound((k, p) -> inquiryRepository.findByAuthorIdAndTargetType(kim.getId(), InquiryTargetType.ADMIN, k.id(), k.pattern(), p), null, oven, cup);
        assertFound((k, p) -> inquiryRepository.findByAuthorIdAndTargetType(kim.getId(), InquiryTargetType.ADMIN, k.id(), k.pattern(), p), "#" + oven2);
        // 점주: 우리 매장 것만
        assertFound((k, p) -> inquiryRepository.findByTargetTypeAndStoreId(InquiryTargetType.ADMIN, hapjeong.getId(), k.id(), k.pattern(), p), "오븐", oven, ownerOven);
        assertFound((k, p) -> inquiryRepository.findByTargetTypeAndStoreId(InquiryTargetType.ADMIN, hapjeong.getId(), k.id(), k.pattern(), p), "하늘", oven, cup);
        // 본사: 고른 역할이 쓴 것만
        assertFound((k, p) -> inquiryRepository.findAdminInquiriesByWriterRole("ROLE_EMPLOYEE", k.id(), k.pattern(), p), "오븐", oven, oven2);
        assertFound((k, p) -> inquiryRepository.findAdminInquiriesByWriterRole("ROLE_EMPLOYEE", k.id(), k.pattern(), p), "합정", oven, cup);
        assertFound((k, p) -> inquiryRepository.findAdminInquiriesByWriterRole("ROLE_EMPLOYEE", k.id(), k.pattern(), p), "100%", cup);
        assertFound((k, p) -> inquiryRepository.findAdminInquiriesByWriterRole("ROLE_OWNER", k.id(), k.pattern(), p), "#" + ownerOven, ownerOven);
    }

    private void assertFound(BiFunction<SearchKeyword, Pageable, Page<Inquiry>> query, String keyword, Long... ids) {
        SearchKeyword k = SearchKeyword.of(keyword);
        assertThat(query.apply(k, PageRequest.of(0, 10)).getContent()).extracting(Inquiry::getId).containsExactlyInAnyOrder(ids);
        assertThat(query.apply(k, PageRequest.of(0, 1)).getTotalElements()).isEqualTo(ids.length);
    }

    private User writer(String name, Store store, String roleName) {
        User u = em.persist(User.builder().email(name + "@test.com").password("p").name(name).phone("010")
                .birthday(LocalDate.of(1990, 1, 1)).store(store).build());
        Role role = em.getEntityManager().createQuery("SELECT r FROM Role r WHERE r.roleName = :n", Role.class)
                .setParameter("n", roleName).getResultStream().findFirst()
                .orElseGet(() -> em.persist(Role.builder().roleName(roleName).build()));
        em.persist(UserRole.builder().user(u).role(role).build());
        return u;
    }

    private Long ask(User author, String title) {
        return inquiryRepository.save(Inquiry.builder().title(title).content("내용").author(author).build()).getId();
    }
}
