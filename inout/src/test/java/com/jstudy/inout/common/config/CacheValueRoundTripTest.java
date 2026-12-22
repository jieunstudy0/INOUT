package com.jstudy.inout.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.service.StoreService;
import com.jstudy.inout.dashboard.dto.DashboardSummaryResponse;
import com.jstudy.inout.stock.dto.admin.StockAdminResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.RedisSerializer;

/**
 * 캐시(@Cacheable)에 담는 값은 Redis에 글자(JSON)로 저장했다가 다시 객체로 읽을 수 있어야 한다.
 * 읽기에 실패해도 캐시 오류를 삼키고 DB에서 다시 읽기 때문에 화면은 멀쩡해 보여, 캐시가 동작하지 않는 것을 놓친다
 * (재고 부족 알림 캐시가 빈 생성자가 없어 한 번도 동작하지 않던 문제).
 * 실제 캐시와 같은 직렬화 도구로, 캐시하는 메서드가 돌려주는 모양 그대로 저장했다 다시 읽어 본다.
 */
class CacheValueRoundTripTest {

    private final RedisSerializer<Object> serializer = new RedisConfig().redisJsonSerializer();

    private Object roundTrip(Object value) {
        return serializer.deserialize(serializer.serialize(value));
    }

    @Test
    @DisplayName("재고 부족·품절 알림(STOCK_ALERTS): 상품 목록을 다시 읽을 수 있다")
    void stockAlerts() {
        List<StockAdminResponse> value = new java.util.ArrayList<>(List.of(StockAdminResponse.builder()
                .itemId(7L).name("원두").categoryName("커피").currentStock(3).minStockLevel(10)
                .deleted(false).createdAt(LocalDateTime.of(2026, 12, 22, 9, 30)).build()));

        Object read = roundTrip(value);

        assertThat(read).isInstanceOf(List.class);
        StockAdminResponse item = (StockAdminResponse) ((List<?>) read).get(0);
        assertThat(item.getItemId()).isEqualTo(7L);
        assertThat(item.getName()).isEqualTo("원두");
        assertThat(item.getCurrentStock()).isEqualTo(3);
        assertThat(item.getCreatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 22, 9, 30));
    }

    @Test
    @DisplayName("본사 대시보드(DASHBOARD_SUMMARY): 집계 결과를 다시 읽을 수 있다")
    void dashboardSummary() {
        assertThat(roundTrip(new DashboardSummaryResponse())).isInstanceOf(DashboardSummaryResponse.class);
    }

    @Test
    @DisplayName("매장 목록(STORE_LIST): 번호·이름 목록을 다시 읽을 수 있다")
    void storeList() {
        Store store1 = mock(Store.class);
        when(store1.getId()).thenReturn(3L);
        when(store1.getName()).thenReturn("강남점");
        StoreRepository repository = mock(StoreRepository.class);
        when(repository.findAll()).thenReturn(List.of(store1));

        Object read = roundTrip(new StoreService(repository).getPublicStoreList());

        assertThat(read).isInstanceOf(List.class);
        Map<?, ?> store = (Map<?, ?>) ((List<?>) read).get(0);
        assertThat(store.get("name")).isEqualTo("강남점");
    }
}
