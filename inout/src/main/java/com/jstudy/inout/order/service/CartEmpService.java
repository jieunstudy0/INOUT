package com.jstudy.inout.order.service;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.dto.CartAddRequest;
import com.jstudy.inout.order.dto.CartResponse;
import com.jstudy.inout.order.entity.Cart;
import com.jstudy.inout.order.entity.CartDetail;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.CartDetailRepository;
import com.jstudy.inout.order.repository.CartRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CartEmpService {
	
	private final CartDetailRepository cartDetailRepository;
	private final UserRepository userRepository;
	private final CartRepository cartRepository;
	private final ItemRepository itemRepository;
	private final OrderRequestRepository orderRequestRepository;
	
    @Transactional
    public void addToCart(Long userId, CartAddRequest request) {
    	
        Cart cart = getOrCreateCart(userId);

        Item item = itemRepository.findById(request.getItemId())
                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));

        addItemToCartInternal(cart, item, request.getQuantity());
    }

    @Transactional
    public void reOrder(Long userId, Long pastOrderId) {

        OrderRequest pastOrder = orderRequestRepository.findWithDetailsGraphById(pastOrderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));

        if (!pastOrder.getRequestUser().getId().equals(userId)) {
            throw new InoutException(ErrorCode.NOT_OWNER, "본인의 발주 내역만 재주문할 수 있습니다.");
        }

        Cart cart = getOrCreateCart(userId);

        for (OrderDetail detail : pastOrder.getOrderDetails()) {
            Item item = detail.getItem();
            if (item.getDeleted() || item.getCurrentStock() == 0) {
                continue; 
            }
            addItemToCartInternal(cart, item, detail.getRequestQuantity());
        }
    }

    private Cart getOrCreateCart(Long userId) {
        return cartRepository.findByUser_Id(userId)
                .orElseGet(() -> cartRepository.save(Cart.builder()
                		.user(userRepository.findById(userId)
                			    .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND)))
                        .build()));
    }

    private void addItemToCartInternal(Cart cart, Item item, int quantity) {
        // 지금 담겨 있는 줄에만 수량을 더한다. 삭제·발주된 줄은 건드리지 않고 새 줄을 만든다.
        Optional<CartDetail> existingDetail =
                cartDetailRepository.findFirstByCartAndItemAndDeletedFalseOrderByCartDetailIdDesc(cart, item);

        if (existingDetail.isPresent()) {
            existingDetail.get().updateQuantity(existingDetail.get().getQuantity() + quantity);
        } else {
            CartDetail cartDetail = CartDetail.builder()
                    .cart(cart)
                    .item(item)
                    .quantity(quantity)
                    .build();
            cartDetailRepository.save(cartDetail);
        }
    }
	
	@Transactional(readOnly = true)
	public CartResponse getCartList(Long userId) {
		
		List<CartDetail> cartDetails = cartDetailRepository.findWithItemByCartUserIdNotDeleted(userId);

	    List<CartResponse.CartItemResponse> itemResponses = cartDetails.stream()
	    	    .map(CartResponse.CartItemResponse::from) 
	    	    .collect(Collectors.toList());

	    int totalQuantity = itemResponses.stream().mapToInt(it -> it.getQuantity()).sum();
	    long totalPrice = itemResponses.stream().mapToLong(it -> it.getSubTotal()).sum();

	    return CartResponse.builder()
	            .items(itemResponses)
	            .totalQuantity(totalQuantity)
	            .totalPrice(totalPrice)
	            .build();
	}
	
	@Transactional
	public void deleteSelectedCartItems(Long userId, List<Long> cartDetailIds) {
	    if (cartDetailIds == null || cartDetailIds.isEmpty()) return;

	    // 내 장바구니 항목만 지운다 — 다른 직원의 cartDetailId를 보내도 지워지지 않는다
	    cartDetailRepository.updateDeletedStatusInBatchByUserId(cartDetailIds, userId);
	}

	@Transactional
	public void deleteAllCartItems(Long userId) {
	    cartDetailRepository.updateAllDeletedStatusByUserId(userId);
	}
	
    @Transactional
    public void updateQuantity(Long userId, Long cartDetailId, int newQuantity) {

        CartDetail cartDetail = cartDetailRepository.findById(cartDetailId)
                .orElseThrow(() -> new InoutException(ErrorCode.CART_ITEM_NOT_FOUND));

        if (!cartDetail.getCart().getUser().getId().equals(userId)) {
            throw new InoutException(ErrorCode.NOT_OWNER, "본인의 장바구니 항목만 수정할 수 있습니다.");
        }
        cartDetail.updateQuantity(newQuantity);
    }
}
