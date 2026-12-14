package com.jstudy.inout.ai.agent.tool.employee;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.DraftTool;
import com.jstudy.inout.ai.agent.tool.DraftType;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.dto.CartAddRequest;
import com.jstudy.inout.order.dto.CartResponse;
import com.jstudy.inout.order.service.CartEmpService;
import com.jstudy.inout.stock.dto.emp.StockUserDetailResponse;
import com.jstudy.inout.stock.service.StockEmpService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class AddToCartTool extends DraftTool {

    private final CartEmpService cartEmpService;
    private final StockEmpService stockEmpService;
    private final NavLinkFactory links;

    /** @param inCart 전부터 담겨 있던 것을 더한 수량 */
    record Added(Long itemId, String itemName, int added, int inCart, int hqStock, boolean hqStockShort) {
    }

    record Failed(Long itemId, String reason) {
    }

    record Result(List<Added> added, List<Failed> failed, Long cartTotalWon) {
    }

    public AddToCartTool(CartEmpService cartEmpService, StockEmpService stockEmpService, NavLinkFactory links) {
        super("addToCart", "장바구니 담기", Set.of(AgentRole.EMPLOYEE),
                ToolSchema.required(ToolSchema.object("items", ToolSchema.list("담을 품목", ToolSchema.required(ToolSchema.object(
                        "itemId", ToolSchema.id("상품 번호. getHqItems나 getStoreStocks에서 본 것"),
                        "quantity", ToolSchema.number("더 담을 수량", 1, 99_999)), "itemId", "quantity"), 20)), "items"),
                "내 장바구니에 본사 상품을 담는다. 이미 담긴 상품은 수량이 더해지므로 같은 부탁에 두 번 부르지 않는다. "
                        + "담기만 하고 기안은 올리지 않는다. 사용자가 담아 달라고 했을 때만 부른다. 상품 번호를 모르면 먼저 조회한다. "
                        + "failed가 있으면 무엇을 왜 못 담았는지 알린다. hqStockShort=true면 본사 재고가 모자라 그 수량으로는 기안이 올라가지 않으니 알린다.");
        this.cartEmpService = cartEmpService;
        this.stockEmpService = stockEmpService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        List<StockUserDetailResponse> items = new ArrayList<>();
        List<Integer> quantities = new ArrayList<>();
        List<Failed> failed = new ArrayList<>();
        for (JsonNode line : args.path("items")) {
            Long itemId = line.path("itemId").asLong();
            int quantity = line.path("quantity").asInt();
            try {
                StockUserDetailResponse item = stockEmpService.getEmployeeStockDetail(itemId);   // 담기는 삭제된 상품을 막지 않는다
                cartEmpService.addToCart(ctx.userId(), new CartAddRequest(itemId, quantity));
                items.add(item);
                quantities.add(quantity);
            } catch (InoutException e) {
                failed.add(new Failed(itemId, e.getMessage()));   // 하나를 못 담아도 나머지는 담는다
            }
        }
        if (items.isEmpty()) {
            throw invalid("담은 품목이 없습니다. " + failed.stream().map(f -> "상품 번호 " + f.itemId() + ": " + f.reason()).collect(Collectors.joining(" ")));
        }
        CartResponse cart = cartEmpService.getCartList(ctx.userId());
        Map<Long, Integer> inCart = cart.getItems().stream()
                .collect(Collectors.toMap(CartResponse.CartItemResponse::getItemId, CartResponse.CartItemResponse::getQuantity, Integer::sum));
        List<Added> added = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            StockUserDetailResponse item = items.get(i);
            int total = inCart.getOrDefault(item.getItemId(), quantities.get(i));
            added.add(new Added(item.getItemId(), item.getName(), quantities.get(i), total, item.getCurrentStock(), item.getCurrentStock() < total));
        }
        return drafted(DraftType.CART, new Result(added, failed, cart.getTotalPrice()), summary(added, failed),
                links.draft(ctx.role(), AgentRoute.EMP_CART, null, "장바구니 확인하고 기안하기", null).orElseThrow());
    }

    private static String summary(List<Added> added, List<Failed> failed) {
        String text = "장바구니에 담음: " + added.stream().map(a -> "%s %,d개".formatted(a.itemName(), a.added())).collect(Collectors.joining(", "));
        String shortages = added.stream().filter(Added::hqStockShort)
                .map(a -> "%s(장바구니 %,d개, 본사 재고 %,d개)".formatted(a.itemName(), a.inCart(), a.hqStock())).distinct().collect(Collectors.joining(", "));
        return text + (failed.isEmpty() ? "" : "\n담지 못한 품목 " + failed.size() + "개")
                + (shortages.isEmpty() ? "" : "\n본사 재고가 모자라 이 수량으로는 기안이 올라가지 않습니다: " + shortages);
    }
}
