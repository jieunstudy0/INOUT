package com.jstudy.inout.common.config;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 하이버네이트가 enum 칼럼에 붙인 "이 값만 허용" 규칙(CHECK)을 없앤다.
 *
 * MySQL 8은 테이블을 만들 때의 enum 값을 {@code notification_chk_1} 같은 규칙으로 남긴다. ddl-auto는 이 규칙을 고치지 않아,
 * 나중에 추가한 값(예: DELIVERY_ARRIVED)을 저장하면 "Check constraint ... is violated"로 실패한다.
 * 값이 올바른지는 자바 enum이 이미 확인한다. 직접 이름을 지은 규칙은 건드리지 않는다.
 */
@Slf4j
@Component
@Order(4)
@RequiredArgsConstructor
public class EnumCheckDropRunner implements ApplicationRunner {

    /** 하이버네이트가 만든 규칙은 이름을 정하지 않아 MySQL이 "테이블_chk_번호"로 짓고, 내용은 "칼럼 in (값, ...)" 하나다 */
    private static final String FIND = """
            SELECT tc.TABLE_NAME AS tbl, cc.CONSTRAINT_NAME AS chk
            FROM information_schema.CHECK_CONSTRAINTS cc
            JOIN information_schema.TABLE_CONSTRAINTS tc
              ON tc.CONSTRAINT_SCHEMA = cc.CONSTRAINT_SCHEMA AND tc.CONSTRAINT_NAME = cc.CONSTRAINT_NAME
            WHERE cc.CONSTRAINT_SCHEMA = DATABASE()
              AND cc.CONSTRAINT_NAME REGEXP CONCAT('^', tc.TABLE_NAME, '_chk_[0-9]+$')
              AND cc.CHECK_CLAUSE REGEXP '^[(]`[a-z_]+` in [(][^()]*[)][)]$'
            """;

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            List<Map<String, Object>> checks = jdbcTemplate.queryForList(FIND);
            for (Map<String, Object> check : checks) {
                jdbcTemplate.execute("ALTER TABLE `" + check.get("tbl") + "` DROP CHECK `" + check.get("chk") + "`");
            }
            if (!checks.isEmpty()) {
                log.info("[스키마] enum 값 제한 {}개를 없앴습니다: {}", checks.size(), checks.stream().map(c -> c.get("chk")).toList());
            }
        } catch (Exception e) {
            // 시작 경계: MySQL 5.7에는 이 규칙이 없어 조회부터 실패한다. 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[스키마] enum 값 제한 정리 스킵: {}", e.getMessage());
        }
    }
}
