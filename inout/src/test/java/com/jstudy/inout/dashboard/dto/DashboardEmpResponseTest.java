package com.jstudy.inout.dashboard.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.dashboard.dto.DashboardEmpResponse.Employment;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DashboardEmpResponseTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    @Test
    @DisplayName("재직일은 입사일이 1일째. 햇수와 달수는 꽉 찬 것만 세고, 입사 전이면 0 이하, 입사일이 없으면 값도 없다")
    void employment() {
        assertThat(of(TODAY)).isEqualTo(new Employment(TODAY, 1, 0, 0));
        assertThat(of(LocalDate.of(2025, 12, 4))).isEqualTo(new Employment(LocalDate.of(2025, 12, 4), 366, 1, 0));
        assertThat(of(LocalDate.of(2025, 12, 5))).isEqualTo(new Employment(LocalDate.of(2025, 12, 5), 365, 0, 11));
        assertThat(of(TODAY.plusDays(5))).isEqualTo(new Employment(TODAY.plusDays(5), -4, 0, 0));
        assertThat(of(null)).isNull();
    }

    private static Employment of(LocalDate hireDate) {
        return Employment.of(hireDate, TODAY);
    }
}
