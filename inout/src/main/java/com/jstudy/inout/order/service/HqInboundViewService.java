package com.jstudy.inout.order.service;

import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.util.SearchKeyword;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.dto.InboundDtos;
import com.jstudy.inout.order.entity.InboundStage;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Vendor;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 본사 [상품·재고 › 입고]의 목록과 상세. 본사가 공장·협력사에 낸 요청만 다루고 매장 발주는 섞지 않는다 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class HqInboundViewService {

    /** 메모 앞뒤에 시스템이 붙인 표시: [직접 작성], [생산 요청], [공급처:…] */
    private static final Pattern MEMO_TAG = Pattern.compile("\\[(직접 작성|생산 요청|공급처:[^\\]]*)\\]");

    private final OrderRequestRepository orderRequestRepository;
    private final DeliveryRepository deliveryRepository;
    private final OrderAdmService orderAdmService;

    /**
     * @param stages  보여 줄 단계들 (탭 하나가 여러 단계일 수 있다: 입고 요청 = DRAFT + REQUESTED)
     * @param keyword 요청번호·품목·공장/협력사·작성자. 있으면 단계별 건수도 찾은 것만 센다 (어느 탭에 있는지 알 수 있게)
     */
    public InboundDtos.ListResult getList(Collection<InboundStage> stages, String keyword) {
        Map<InboundStage, Long> counts = new EnumMap<>(InboundStage.class);
        for (InboundStage stage : InboundStage.values()) {
            counts.put(stage, 0L);
        }
        List<OrderRequest> all = orderRequestRepository.findAllHqPurchasesWithDetails();
        SearchKeyword search = SearchKeyword.of(keyword);
        if (!search.isEmpty()) {
            all = all.stream().filter(o -> matches(o, search)).toList();
        }
        all.forEach(o -> counts.merge(o.inboundStage(), 1L, Long::sum));

        List<OrderRequest> picked = all.stream().filter(o -> stages.contains(o.inboundStage())).toList();
        Map<Long, LocalDateTime> completedAt = completedTimes(picked);
        return new InboundDtos.ListResult(counts, picked.stream().map(o -> toRow(o, completedAt.get(o.getId()))).toList());
    }

    public InboundDtos.Detail getDetail(Long id) {
        OrderRequest o = orderRequestRepository.findByIdWithDetails(id).filter(OrderRequest::isHqPurchase)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND, "입고 요청을 찾을 수 없습니다."));
        Delivery d = deliveryRepository.findDetailByOrderId(id).orElse(null);
        InboundStage stage = o.inboundStage();
        boolean ai = isAi(o);
        return new InboundDtos.Detail(id, stage, ai, UserDisplayNames.displayName(o.getRequestUser()),
                Vendor.phoneOf(o.getVendor()), cleanMemo(o.getMemo()),
                ai && stage != InboundStage.DRAFT && stage != InboundStage.CLOSED ? o.getProcessDate() : null,
                o.getSupplierRepliedAt(), d == null ? null : d.getShippedAt(),
                stage == InboundStage.COMPLETED && d != null ? completedAt(d) : null,
                d == null || d.getReceivedBy() == null ? null : UserDisplayNames.displayName(d.getReceivedBy()),
                d == null ? null : d.getCarrier(), d == null ? null : d.getTrackingNumber(),
                orderAdmService.getOrderDetail(id));
    }

    /** 목록에 보이는 값으로만 찾는다. AI 초안은 작성자 대신 "AI 초안"이라고 보이므로 이름으로 찾지 않는다 */
    private static boolean matches(OrderRequest o, SearchKeyword search) {
        return o.getId().equals(search.id()) || search.in(o.vendorName())
                || (!isAi(o) && search.in(UserDisplayNames.displayName(o.getRequestUser())))
                || shownLines(o).stream().anyMatch(d -> search.in(d.getItem().getName()));
    }

    /** 반려한 품목은 보내지 않으므로 뺀다 (모두 반려해 닫힌 요청은 원래 품목을 보여 준다) */
    private static List<OrderDetail> shownLines(OrderRequest o) {
        List<OrderDetail> live = o.getOrderDetails().stream().filter(d -> d.getStatus() != OrderDetailStatus.REJECTED).toList();
        return live.isEmpty() ? o.getOrderDetails() : live;
    }

    private InboundDtos.Row toRow(OrderRequest o, LocalDateTime completedAt) {
        List<OrderDetail> lines = shownLines(o);
        InboundStage stage = o.inboundStage();
        return new InboundDtos.Row(o.getId(), stage, OrderAdmService.hqInboundLabel(o), isAi(o), o.isProduction(), o.vendorName(),
                lines.isEmpty() ? null : lines.get(0).getItem().getName(), lines.size(),
                lines.stream().mapToInt(OrderDetail::getRequestQuantity).sum(), o.getTotalPrice(),
                UserDisplayNames.displayName(o.getRequestUser()), o.getRequestDate(),
                stage == InboundStage.REQUESTED || stage == InboundStage.ACCEPTED ? o.expectedInboundAt() : null,
                stage == InboundStage.COMPLETED ? completedAt : null);
    }

    private Map<Long, LocalDateTime> completedTimes(List<OrderRequest> orders) {
        List<Long> ids = orders.stream().filter(o -> o.inboundStage() == InboundStage.COMPLETED).map(OrderRequest::getId).toList();
        Map<Long, LocalDateTime> result = new HashMap<>();
        if (!ids.isEmpty()) {
            deliveryRepository.findByOrderRequest_IdIn(ids).forEach(d -> result.put(d.getOrderRequest().getId(), completedAt(d)));
        }
        return result;
    }

    private static LocalDateTime completedAt(Delivery d) {
        return d.getReceivedAt() != null ? d.getReceivedAt() : d.getDeliveredAt();
    }

    private static boolean isAi(OrderRequest o) {
        return o.getOrderDetails().stream().anyMatch(OrderDetail::isAiSuggested);
    }

    static String cleanMemo(String memo) {
        String text = memo == null ? "" : MEMO_TAG.matcher(memo).replaceAll(" ").replaceAll("\\s+", " ").trim();
        return text.isEmpty() ? null : text;
    }
}
