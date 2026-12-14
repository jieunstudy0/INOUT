package com.jstudy.inout.common.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.AccessLevel;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
@Table(name = "store")
public class Store {

    public static final String HEADQUARTERS_SUFFIX = "본사";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "store_id")
    private Long id;

    @Column(nullable = false, unique = true)
    private String name; 

    @Column(nullable = false)
    private String address; 

    private String phone;

    /** 본사 사무실 행(이름이 "본사"로 끝남). 본사 관리자의 소속이고, 매장이 아니므로 가입할 때 근무할 매장으로 고를 수 없다 */
    public boolean isHeadquarters() {
        return name != null && name.endsWith(HEADQUARTERS_SUFFIX);
    }
}
