package com.jstudy.inout.common.config;

import com.jstudy.inout.common.dto.ResponseResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "더미 데이터 관리", description = "테스트 환경 데이터 초기화 (로컬/데모 환경 전용)")
@RestController
@RequestMapping("/api/dummy")
@Profile({"local", "demo", "dev"})
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class DummyDataController {

    private final DummyDataService dummyDataService;
    private final com.jstudy.inout.common.config.demo.DemoSupplySetup demoSupplySetup;

    @Operation(
            summary = "더미 데이터 전체 초기화 및 재생성",
            description = """
                    기존 DB 데이터(상품·매장·유저 포함)를 모두 삭제한 뒤, 운영 중인 매장처럼 보이는 데모 데이터를 다시 만듭니다.
                    (매장 5곳·상품 64종·지난 3주 발주·배송·수령·매장 재고·실사·수정 요청·연차·문의·알림)
                    - ROLE_ADMIN: admin1@test.com, admin2@test.com (store=null)
                    - ROLE_OWNER: owner1~5@test.com (합정·연남·성수·판교·해운대점)
                    - ROLE_EMPLOYEE: emp1~20@test.com (매장마다 4명, emp20은 휴직·emp19는 잠금)
                    - 비밀번호: DEMO_PASSWORD (로컬 기본값 inout1234!)
                    """)
    @PostMapping("/reset")
    public ResponseEntity<?> resetDummyData() {
        dummyDataService.clearAllData();
        dummyDataService.generateDummyData();
        dummyDataService.settleDemoNotifications();
        return ResponseResult.successWithMessage("더미 데이터가 성공적으로 초기화 및 생성되었습니다.");
    }

    @Operation(summary = "데모 공장·협력사·상품 맞추기 (기존 데이터 유지)",
            description = "공장 3곳(원두·베이커리·음료 재료)과 협력사 2곳을 준비하고, 상품표에 없는 상품만 더합니다. 재고·발주와 직접 등록한 상품은 바꾸지 않습니다.")
    @PostMapping("/supply")
    public ResponseEntity<?> applySupply() {
        return ResponseResult.success("데모 공장·협력사·상품을 맞췄습니다.", demoSupplySetup.apply());
    }

    @Operation(summary = "데모 원가 채우기 (기존 데이터 유지)",
            description = "상품표에 있는 상품의 공급처별 원가와, 원가 없이 이미 나간 매장 발주 품목의 원가를 데모 값으로 채웁니다. 적혀 있는 원가는 바꾸지 않습니다.")
    @PostMapping("/costs")
    public ResponseEntity<?> fillCosts() {
        return ResponseResult.success("데모 원가를 채웠습니다.", demoSupplySetup.fillCosts());
    }

    @Operation(
            summary = "유저·권한만 3역할로 재초기화 (상품·매장 유지)",
            description = """
                    예전 이름이 남아 있는 API입니다. 지금은 /reset과 같이 전체 데모 데이터를 다시 만듭니다.
                    - ROLE_ADMIN: admin1@test.com, admin2@test.com (store=null)
                    - ROLE_OWNER: owner1~5@test.com (합정·연남·성수·판교·해운대점)
                    - ROLE_EMPLOYEE: emp1~20@test.com (매장마다 4명)
                    - 비밀번호: DEMO_PASSWORD (로컬 기본값 inout1234!)
                    """)
    @PostMapping("/reset-users")
    public ResponseEntity<?> resetUsersOnly() {
        dummyDataService.resetUsersOnly();
        dummyDataService.settleDemoNotifications();
        return ResponseResult.successWithMessage(
                "상품·매장은 유지한 채 유저·권한이 3역할 구조로 재초기화되었습니다.");
    }
}
