package com.jstudy.inout.inquiry.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.util.SearchKeyword;
import com.jstudy.inout.inquiry.dto.*;
import com.jstudy.inout.inquiry.entity.Inquiry;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import com.jstudy.inout.inquiry.repository.InquiryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.UUID;


@Slf4j 
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InquiryService {

    private final InquiryRepository inquiryRepository;
    private final UserRepository userRepository;

    @Value("${file.upload.dir:./uploads/inquiries/}")
    private String uploadDir;

    @Transactional
    public Long createInquiry(Long userId, InquiryCreateRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));

        String originalFileName = null;
        String savedFilePath = null;
        MultipartFile file = request.getFile();

        if (file != null && !file.isEmpty()) {
            originalFileName = file.getOriginalFilename();
            
            String uuid = UUID.randomUUID().toString();
            String extension = "";
            
            if (originalFileName != null && originalFileName.contains(".")) {
                extension = originalFileName.substring(originalFileName.lastIndexOf("."));
            }
            String savedFileName = uuid + extension;

            try {
                Path uploadPath = Paths.get(uploadDir).toAbsolutePath().normalize();
                
                if (!Files.exists(uploadPath)) {
                    Files.createDirectories(uploadPath);
                }

                Path targetLocation = uploadPath.resolve(savedFileName);

                file.transferTo(targetLocation.toFile());
                
                savedFilePath = "/uploads/inquiries/" + savedFileName; 
                
            } catch (IOException e) {
                log.error("파일 저장 실패: {}", e.getMessage(), e);
                throw new InoutException(ErrorCode.FILE_UPLOAD_ERROR, e);
            }
        }

        InquiryTargetType targetType = request.getTargetType() != null
                ? request.getTargetType()
                : InquiryTargetType.ADMIN;

        Inquiry inquiry = Inquiry.builder()
                .title(request.getTitle())
                .content(request.getContent())
                .author(user)
                .targetType(targetType)
                .originalFileName(originalFileName)
                .savedFilePath(savedFilePath)
                .build();

        return inquiryRepository.save(inquiry).getId();
    }

    // EMP: 본사/점주 대상별 조회
    public Page<InquiryListResponse> getEmpInquiriesByTarget(Long userId, InquiryTargetType targetType, String keyword, Pageable pageable) {
        SearchKeyword search = SearchKeyword.of(keyword);
        return toList(inquiryRepository.findByAuthorIdAndTargetType(userId, targetType, search.id(), search.pattern(), pageable));
    }

    // OWNER: 매장 직원이 점주에게 보낸 문의 (targetType = OWNER)
    public Page<InquiryListResponse> getOwnerInquiriesFromStaff(Long storeId, String keyword, Pageable pageable) {
        SearchKeyword search = SearchKeyword.of(keyword);
        return toList(inquiryRepository.findByTargetTypeAndStoreId(InquiryTargetType.OWNER, storeId, search.id(), search.pattern(), pageable));
    }

    // OWNER: 매장(점주+직원)이 본사로 보낸 문의 (targetType = ADMIN)
    public Page<InquiryListResponse> getOwnerInquiriesToAdmin(Long storeId, String keyword, Pageable pageable) {
        SearchKeyword search = SearchKeyword.of(keyword);
        return toList(inquiryRepository.findByTargetTypeAndStoreId(InquiryTargetType.ADMIN, storeId, search.id(), search.pattern(), pageable));
    }

    // ADMIN: 본사가 아직 답변하지 않은 문의 (점주·직원)
    public Page<InquiryListResponse> getWaitingInquiries(String keyword, Pageable pageable) {
        SearchKeyword search = SearchKeyword.of(keyword);
        return toList(inquiryRepository.findWaitingForHq(search.id(), search.pattern(), pageable));
    }

    // ADMIN: 점주가 본사로 보낸 문의
    public Page<InquiryListResponse> getAdminInquiriesFromOwners(String keyword, Pageable pageable) {
        SearchKeyword search = SearchKeyword.of(keyword);
        return toList(inquiryRepository.findAdminInquiriesByWriterRole("ROLE_OWNER", search.id(), search.pattern(), pageable));
    }

    // ADMIN: 직원이 본사로 보낸 문의
    public Page<InquiryListResponse> getAdminInquiriesFromEmployees(String keyword, Pageable pageable) {
        SearchKeyword search = SearchKeyword.of(keyword);
        return toList(inquiryRepository.findAdminInquiriesByWriterRole("ROLE_EMPLOYEE", search.id(), search.pattern(), pageable));
    }

    private Page<InquiryListResponse> toList(Page<Inquiry> inquiries) {
        Set<Long> answered = inquiries.isEmpty() ? Set.of()
                : inquiryRepository.findAnsweredIds(inquiries.map(Inquiry::getId).getContent());
        return inquiries.map(i -> InquiryListResponse.from(i, answered.contains(i.getId())));
    }

    @Transactional
    public InquiryDetailResponse getInquiryDetail(Long inquiryId, Long userId, boolean isAdmin) {
        return getInquiryDetail(inquiryId, userId, isAdmin, null);
    }

    @Transactional
    public InquiryDetailResponse getInquiryDetail(Long inquiryId, Long userId, boolean isAdmin, Long ownerStoreId) {
        Inquiry inquiry = findReadable(inquiryId, userId, isAdmin, ownerStoreId, "조회 권한이 없습니다.");

        if (isAdmin && !inquiry.isRead()) {
            inquiry.markAsRead();
        }

        return InquiryDetailResponse.from(inquiry, inquiry.isReceivedBy(userId, isAdmin, ownerStoreId),
                inquiry.getAuthor().getId().equals(userId));
    }

    /** 문의를 볼 수 있는 사람: 작성자, 작성자와 같은 매장의 점주, 본사. 글과 첨부파일에 같은 규칙을 쓴다 */
    private Inquiry findReadable(Long inquiryId, Long userId, boolean isAdmin, Long ownerStoreId, String deniedMessage) {
        Inquiry inquiry = inquiryRepository.findById(inquiryId)
                .orElseThrow(() -> new InoutException(ErrorCode.INQUIRY_NOT_FOUND));

        boolean isAuthor = inquiry.getAuthor().getId().equals(userId);
        boolean isOwnerOfStore = ownerStoreId != null
                && inquiry.getAuthor().getStore() != null
                && ownerStoreId.equals(inquiry.getAuthor().getStore().getId());

        if (!isAdmin && !isAuthor && !isOwnerOfStore) {
            throw new InoutException(ErrorCode.FORBIDDEN, deniedMessage);
        }
        return inquiry;
    }

    @Transactional
    public void deleteInquiry(Long inquiryId, Long userId) {
        Inquiry inquiry = inquiryRepository.findById(inquiryId)
                .orElseThrow(() -> new InoutException(ErrorCode.INQUIRY_NOT_FOUND));

        if (!inquiry.getAuthor().getId().equals(userId)) {
            throw new InoutException(ErrorCode.NOT_OWNER, "본인이 작성한 문의글만 삭제할 수 있습니다.");
        }

        inquiryRepository.delete(inquiry);
        deleteFileAfterCommit(inquiry.getSavedFilePath());
    }

    /** 파일은 되돌릴 수 없으므로 글 삭제가 확정된 뒤에 지운다. 파일을 못 지워도 글은 이미 지워졌으니 기록만 남긴다 */
    private void deleteFileAfterCommit(String savedFilePath) {
        if (savedFilePath == null || savedFilePath.isBlank()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    Files.deleteIfExists(resolveStoredFilePath(savedFilePath));
                } catch (IOException | RuntimeException e) {
                    log.warn("문의 첨부파일 삭제 실패. path={}", savedFilePath, e);
                }
            }
        });
    }

    /**
     * 문의 첨부파일 다운로드용 리소스 조회.
     * 문의 글을 볼 수 있는 사람은 첨부파일도 받을 수 있습니다.
     * @param ownerStoreId 점주일 때만 그 매장 번호, 점주가 아니면 null
     */
    public InquiryFileResource getInquiryFileResource(Long inquiryId, Long userId, boolean isAdmin, Long ownerStoreId) {
        Inquiry inquiry = findReadable(inquiryId, userId, isAdmin, ownerStoreId, "다운로드 권한이 없습니다.");

        String savedFilePath = inquiry.getSavedFilePath();
        String originalFileName = inquiry.getOriginalFileName();
        if (savedFilePath == null || savedFilePath.isBlank()
                || originalFileName == null || originalFileName.isBlank()) {
            throw new InoutException(ErrorCode.FILE_NOT_FOUND);
        }

        try {
            Path filePath = resolveStoredFilePath(savedFilePath);
            Resource resource = new UrlResource(filePath.toUri());
            if (!resource.exists() || !resource.isReadable()) {
                log.warn("첨부파일 리소스를 읽을 수 없음. inquiryId={}, path={}", inquiryId, filePath);
                throw new InoutException(ErrorCode.FILE_NOT_FOUND);
            }

            String contentType = Files.probeContentType(filePath);
            if (contentType == null || contentType.isBlank()) {
                contentType = "application/octet-stream";
            }

            return new InquiryFileResource(resource, originalFileName, contentType);
        } catch (MalformedURLException e) {
            log.error("첨부파일 URL 생성 실패: {}", e.getMessage(), e);
            throw new InoutException(ErrorCode.FILE_DOWNLOAD_ERROR, e);
        } catch (IOException e) {
            log.error("첨부파일 Content-Type 조회 실패: {}", e.getMessage(), e);
            throw new InoutException(ErrorCode.FILE_DOWNLOAD_ERROR, e);
        }
    }

    private Path resolveStoredFilePath(String savedFilePath) {
        Path configuredUploadDir = Paths.get(uploadDir).toAbsolutePath().normalize();
        String fileName = Paths.get(savedFilePath).getFileName().toString();
        Path candidate = configuredUploadDir.resolve(fileName).normalize();

        if (!candidate.startsWith(configuredUploadDir)) {
            throw new InoutException(ErrorCode.INVALID_FILE_PATH);
        }
        return candidate;
    }

    public record InquiryFileResource(Resource resource, String originalFileName, String contentType) {}
}