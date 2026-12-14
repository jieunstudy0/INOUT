package com.jstudy.inout.inquiry.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.jstudy.inout.inquiry.entity.Inquiry;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;

public interface InquiryRepository extends JpaRepository<Inquiry, Long> {

    /** AI 초안을 만들 문의: 아직 답변도 초안도 없는 것. 오래된 것부터 */
    @Query("SELECT i.id FROM Inquiry i WHERE i.aiDraftAnswer IS NULL " +
           "AND NOT EXISTS (SELECT 1 FROM InquiryComment c WHERE c.inquiry = i AND c.answer = true) ORDER BY i.createdAt ASC, i.id ASC")
    List<Long> findIdsToDraft(Pageable pageable);

    /** AI 초안에 쓸 작성자·매장·역할을 함께 읽는다 (트랜잭션 밖에서 쓰므로 나중에 읽을 수 없다) */
    @Query("SELECT i FROM Inquiry i JOIN FETCH i.author a LEFT JOIN FETCH a.store " +
           "LEFT JOIN FETCH a.userRoles ur LEFT JOIN FETCH ur.role WHERE i.id = :id")
    Optional<Inquiry> findToDraft(@Param("id") Long id);

    /** 이 중에서 답변이 달린 문의 번호 */
    @Query("SELECT DISTINCT c.inquiry.id FROM InquiryComment c WHERE c.answer = true AND c.inquiry.id IN :ids")
    Set<Long> findAnsweredIds(@Param("ids") Collection<Long> ids);

    /** 본사로 온 문의 중 아직 답변이 없는 것. 열어 보기만 한 문의도 들어간다. 직원이 점주에게 보낸 문의는 본사 일이 아니다 */
    String WAITING = "WHERE i.targetType = 'ADMIN' AND NOT EXISTS (SELECT 1 FROM InquiryComment c WHERE c.inquiry = i AND c.answer = true)";

    @Query("SELECT count(i) FROM Inquiry i " + WAITING)
    long countWaitingForHq();

    /** 답변 대기 문의 중 AI 답변 초안이 있는 것 */
    @Query("SELECT count(i) FROM Inquiry i " + WAITING + " AND i.aiDraftAnswer IS NOT NULL")
    long countWaitingForHqWithAiDraft();

    /** 검색 조건: 문의 번호·제목·작성자·매장 이름. pattern이 null이면 쓰지 않는다 (SearchKeyword) */
    String SEARCH = " AND (:pattern IS NULL OR i.id = :searchId OR LOWER(i.title) LIKE :pattern ESCAPE '!' " +
                    "OR LOWER(a.name) LIKE :pattern ESCAPE '!' OR LOWER(s.name) LIKE :pattern ESCAPE '!')";
    String LIST = "SELECT i FROM Inquiry i JOIN FETCH i.author a LEFT JOIN FETCH a.store s ";
    String COUNT = "SELECT count(i) FROM Inquiry i JOIN i.author a LEFT JOIN a.store s ";
    String LATEST = " ORDER BY i.createdAt DESC, i.id DESC";

    // ── EMP: 본인이 본사 또는 점주에게 작성한 문의 ────────────────────────────────
    String BY_AUTHOR = "WHERE a.id = :userId AND i.targetType = :targetType";

    @Query(value = LIST + BY_AUTHOR + SEARCH + LATEST, countQuery = COUNT + BY_AUTHOR + SEARCH)
    Page<Inquiry> findByAuthorIdAndTargetType(
            @Param("userId") Long userId,
            @Param("targetType") InquiryTargetType targetType,
            @Param("searchId") Long searchId,
            @Param("pattern") String pattern,
            Pageable pageable);

    // ── OWNER: 본인 매장에서 점주(OWNER) 또는 본사(ADMIN)로 보낸 문의 ─────────────
    String BY_STORE = "WHERE i.targetType = :targetType AND s.id = :storeId";

    @Query(value = LIST + BY_STORE + SEARCH + LATEST, countQuery = COUNT + BY_STORE + SEARCH)
    Page<Inquiry> findByTargetTypeAndStoreId(
            @Param("targetType") InquiryTargetType targetType,
            @Param("storeId") Long storeId,
            @Param("searchId") Long searchId,
            @Param("pattern") String pattern,
            Pageable pageable);

    // ── ADMIN: 답변 대기. 오래 기다린 것부터 ──────────────────────────────────────
    @Query(value = LIST + WAITING + SEARCH + " ORDER BY i.createdAt ASC, i.id ASC", countQuery = COUNT + WAITING + SEARCH)
    Page<Inquiry> findWaitingForHq(@Param("searchId") Long searchId, @Param("pattern") String pattern, Pageable pageable);

    // ── ADMIN: 작성자 역할(점주·직원)별 본사 문의 ─────────────────────────────────
    String BY_WRITER_ROLE = "WHERE i.targetType = 'ADMIN' " +
                            "AND EXISTS (SELECT ur FROM UserRole ur JOIN ur.role r " +
                            "            WHERE ur.user = a AND r.roleName = :roleName)";

    @Query(value = LIST + BY_WRITER_ROLE + SEARCH + LATEST, countQuery = COUNT + BY_WRITER_ROLE + SEARCH)
    Page<Inquiry> findAdminInquiriesByWriterRole(
            @Param("roleName") String roleName,
            @Param("searchId") Long searchId,
            @Param("pattern") String pattern,
            Pageable pageable);

    long countByIsReadFalse();

    long countByAiDraftAnswerIsNotNull();
}
