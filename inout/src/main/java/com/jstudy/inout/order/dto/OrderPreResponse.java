package com.jstudy.inout.order.dto;

import java.util.List;
import java.util.stream.Collectors;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.order.entity.CartDetail;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class OrderPreResponse {

    private String storeName;
    
    private String employeeName;
    
    private String storeAddress;
    
    private List<OrderItemDto> items;
    
    private Integer totalQuantity;
    
    private Long totalPrice;

    /** 같은 매장 사람이 이미 보낸 발주와 겹치는 것 (없으면 빈 목록) */
    private List<OrderOverlap> overlaps;

    public static OrderPreResponse from(User user, List<CartDetail> cartDetails, List<OrderOverlap> overlaps) {
        String address = user.getStore() != null ? user.getStore().getAddress() : "";
        return OrderPreResponse.builder()
                .storeName(UserDisplayNames.storeName(user))
                .employeeName(UserDisplayNames.displayName(user))
                .storeAddress(address != null ? address : "")
                .items(cartDetails.stream().map(OrderItemDto::from).collect(Collectors.toList()))
                .totalQuantity(cartDetails.stream().mapToInt(CartDetail::getQuantity).sum())
                .totalPrice(cartDetails.stream().mapToLong(cd -> (long) cd.getQuantity() * cd.getItem().getUnitPrice()).sum())
                .overlaps(overlaps)
                .build();
    }
}
