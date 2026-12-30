package com.jstudy.inout.common.auth.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UserDailyDepositLimitTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 28);
    private static final LocalDate TUESDAY = MONDAY.plusDays(1);

    @Test
    @DisplayName("같은 날 쓴 금액은 더해지고, 한도를 넘으면 거절되며 사용액은 그대로다")
    void sameDay_accumulatesUpToLimit() {
        User user = User.builder().dailyDepositLimit(50_000L).build();

        user.consumeDailyDeposit(20_000L, MONDAY);
        user.consumeDailyDeposit(30_000L, MONDAY);

        assertThat(user.depositUsedOn(MONDAY)).isEqualTo(50_000L);
        assertThatThrownBy(() -> user.consumeDailyDeposit(1L, MONDAY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("1일 예치금 사용 한도를 초과했습니다");
        assertThat(user.depositUsedOn(MONDAY)).isEqualTo(50_000L);
    }

    @Test
    @DisplayName("날이 바뀌면 되돌리는 작업 없이도 0원부터 다시 센다")
    void nextDay_startsFromZero() {
        User user = User.builder().dailyDepositLimit(50_000L).build();
        user.consumeDailyDeposit(50_000L, MONDAY);

        assertThat(user.depositUsedOn(TUESDAY)).isZero();
        user.consumeDailyDeposit(40_000L, TUESDAY);

        assertThat(user.depositUsedOn(TUESDAY)).isEqualTo(40_000L);
    }

    @Test
    @DisplayName("날짜 칸이 생기기 전에 쌓인 금액은 오늘 쓴 금액으로 보지 않는다")
    void amountWithoutDate_isIgnored() {
        User user = User.builder().dailyDepositLimit(300_000L).todayUsedDeposit(273_100L).build();

        user.consumeDailyDeposit(56_000L, MONDAY);

        assertThat(user.depositUsedOn(MONDAY)).isEqualTo(56_000L);
    }

    @Test
    @DisplayName("한도가 없으면 얼마든지 쓸 수 있고 사용액은 센다")
    void unlimited() {
        User user = User.builder().build();
        user.consumeDailyDeposit(9_999_999L, MONDAY);
        assertThat(user.depositUsedOn(MONDAY)).isEqualTo(9_999_999L);
    }
}
