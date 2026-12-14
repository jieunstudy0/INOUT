package com.jstudy.inout.stock.service;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.stock.dto.admin.VendorCreateRequest;
import com.jstudy.inout.stock.entity.Vendor;
import com.jstudy.inout.stock.repository.VendorRepository;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 협력사·자체 공장 목록과 등록 (상품 상세에서 고르고, 없으면 그 자리에서 등록한다) */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VendorAdmService {

    private final VendorRepository vendorRepository;

    public List<Map<String, Object>> list() {
        return vendorRepository.findAllByOrderByNameAsc().stream().map(VendorAdmService::toMap).toList();
    }

    @Transactional
    public Map<String, Object> create(VendorCreateRequest request) {
        String name = request.name().trim();
        if (vendorRepository.existsByName(name)) {
            throw new InoutException(ErrorCode.VENDOR_DUPLICATE);
        }
        Vendor saved = vendorRepository.save(Vendor.builder()
                .name(name)
                .phone(request.phone() == null || request.phone().isBlank() ? null : request.phone().trim())
                .leadTimeDays(request.leadTimeDays())
                .type(request.type())
                .build());
        return toMap(saved);
    }

    private static Map<String, Object> toMap(Vendor v) {
        return Map.of(
                "vendorId", v.getId(),
                "name", v.getName(),
                "phone", v.getPhone() == null ? "" : v.getPhone(),
                "leadTimeDays", v.getLeadTimeDays(),
                "type", v.getType().name(),
                "typeLabel", v.getType().getLabel(),
                "paused", v.isPaused());
    }
}
