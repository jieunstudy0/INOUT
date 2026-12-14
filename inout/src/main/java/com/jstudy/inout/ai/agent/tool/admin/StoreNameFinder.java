package com.jstudy.inout.ai.agent.tool.admin;

import com.jstudy.inout.common.auth.dto.UserDetailDto;
import com.jstudy.inout.common.auth.service.UserManageService;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 본사가 말한 매장 이름을 매장 번호로 바꾼다. 하나로 정해지지 않으면 후보를 알려 줘 AI가 사용자에게 되묻게 한다 */
@Component
@RequiredArgsConstructor
public class StoreNameFinder {

    private static final int CANDIDATES = 20;

    private final UserManageService userManageService;

    /** 이름을 주지 않았으면 null (모든 매장) */
    Long find(String storeName) {
        if (storeName == null) {
            return null;
        }
        String wanted = compact(storeName);
        List<UserDetailDto.StoreOption> stores = userManageService.getStores();
        List<UserDetailDto.StoreOption> same = stores.stream().filter(s -> compact(s.getName()).equals(wanted)).toList();
        List<UserDetailDto.StoreOption> found = !same.isEmpty() ? same
                : stores.stream().filter(s -> compact(s.getName()).contains(wanted)).toList();
        if (found.size() == 1) {
            return found.get(0).getId();
        }
        throw new InoutException(ErrorCode.VALIDATION_ERROR, found.isEmpty()
                ? "그 이름의 매장이 없습니다. 매장 목록: " + names(stores)
                : "그 이름의 매장이 여러 곳입니다. 어느 매장인지 사용자에게 물어보세요: " + names(found));
    }

    private static String compact(String name) {
        return name.replaceAll("\\s", "").toLowerCase();
    }

    private static String names(List<UserDetailDto.StoreOption> stores) {
        return stores.stream().limit(CANDIDATES).map(UserDetailDto.StoreOption::getName).collect(Collectors.joining(", "))
                + (stores.size() > CANDIDATES ? " 외 " + (stores.size() - CANDIDATES) + "곳" : "");
    }
}
