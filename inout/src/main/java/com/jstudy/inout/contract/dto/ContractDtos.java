package com.jstudy.inout.contract.dto;

import com.jstudy.inout.contract.entity.ContractAction;
import com.jstudy.inout.contract.entity.ContractRole;
import com.jstudy.inout.contract.entity.ContractStatus;
import com.jstudy.inout.contract.entity.WageType;
import com.jstudy.inout.contract.service.ContractRules;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class ContractDtos {

    private ContractDtos() {
    }

    /** 목록 한 줄. 서명 그림과 주소·생년월일은 넣지 않는다 */
    public record Row(Long id, Long workerId, String workerName, String storeName, ContractStatus status,
                      LocalDate startDate, LocalDate endDate, WageType wageType, Long wage,
                      LocalDateTime createdAt, LocalDateTime completedAt, Long previousId) {
    }

    /** revision: 화면이 보던 내용의 번호. reason: 쓰는 중이 아닌 계약서를 고칠 때 필수 */
    public record EditRequest(@NotNull(message = "계약서를 다시 불러온 뒤 시도해 주세요.") Integer revision,
                              @NotNull(message = "계약 내용이 필요합니다.") @Valid ContractTerms terms,
                              @Size(max = 200, message = "이유는 200자 이하로 입력해 주세요.") String reason) {
    }

    public record SignRequest(@NotNull(message = "계약서를 다시 불러온 뒤 시도해 주세요.") Integer revision,
                              @NotBlank(message = "서명을 그려 주세요.") String signature,
                              boolean agreed) {
    }

    public record CancelRequest(@Size(max = 200, message = "이유는 200자 이하로 입력해 주세요.") String reason) {
    }

    /** 계약서를 쓰지 않은 직원 (점주) */
    public record MissingWorker(Long userId, String name, String phone) {
    }

    public record Log(String actorName, ContractRole actorRole, ContractAction action, String reason, List<String> changes, LocalDateTime createdAt) {
    }

    public record Sign(String name, String image, LocalDateTime signedAt) {
    }

    public record Detail(Long id, ContractStatus status, int revision, Long previousId,
                         String storeName, String storeAddress, String storePhone,
                         Long workerId, String workerName, String workerPhone, LocalDate workerBirthday,
                         ContractTerms terms, int weeklyMinutes, long minimumWage,
                         Sign workerSign, Sign ownerSign, LocalDateTime createdAt, LocalDateTime completedAt,
                         /** 서명하기 전에 꼭 고칠 것 / 알고 있어야 할 것 */
                         List<ContractRules.Problem> problems, List<String> warnings,
                         List<Log> logs,
                         boolean canEdit, boolean canSign, boolean canCancel) {
    }
}
