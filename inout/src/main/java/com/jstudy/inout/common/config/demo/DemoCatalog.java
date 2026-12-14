package com.jstudy.inout.common.config.demo;

import com.jstudy.inout.common.config.demo.DemoProductImages.Shape;
import java.util.List;

/**
 * 데모 상품표와 공급처. 전체 초기화({@link DemoDataGenerator})와 지금 DB에 더하기({@link DemoSupplySetup})가 같은 표를 쓴다.
 *
 * <p>공급 구조: 원두·베이커리·음료 재료는 자체 공장 3곳이 만들고, 공장이 만들 수 없을 때만 식재료 협력사에서 급하게 받는다.
 * 직접 만들지 않는 포장재·소모품은 포장재 협력사, 유제품은 식재료 협력사가 평소 공급처다.
 */
final class DemoCatalog {

    private DemoCatalog() {
    }

    record Product(String key, String category, String name, String unit, long price, int hqMin,
                   int hqStock, String description, Shape shape, String label, String color, String location) {
    }

    /** 공급처. categories: 이곳이 평소에 맡는 상품 분류 */
    record Supplier(String name, String phone, int leadTimeDays, List<String> categories) {
    }

    /** 컵·뚜껑·소모품처럼 한 번에 많이 사 두는 물건의 평소 공급처 */
    static final Supplier PACKAGING_VENDOR = new Supplier("(주)그린서플라이", "032-560-0707", 7, List.of("포장재", "소모품"));
    /** 유제품의 평소 공급처이자, 공장이 멈췄을 때 원두·베이커리·음료 재료를 빨리(2일) 받는 곳 */
    static final Supplier FOOD_VENDOR = new Supplier("(주)새벽콜드체인", "031-8017-0202", 2, List.of("유제품"));
    /** 이제 쓰지 않는 예전 데모 협력사 */
    static final String RETIRED_VENDOR = "(주)한빛로스터리";

    static final List<Supplier> FACTORIES = List.of(
            new Supplier("인아웃 파주 공장", "031-940-0100", 3, List.of("원두")),
            new Supplier("인아웃 인천 공장", "032-710-0300", 3, List.of("베이커리")),
            new Supplier("인아웃 평택 공장", "031-650-0200", 4, List.of("시럽·소스", "파우더·차")));

    static final List<Product> PRODUCTS = List.of(
            p("house-blend", "원두", "하우스 블렌드 원두 1kg", "봉", 28_000, 30, 240, "브라질·콜롬비아 블렌드. 아메리카노·라떼 기본 원두", Shape.BAG, "HOUSE", "#6b3f24", "A-01"),
            p("decaf", "원두", "디카페인 블렌드 원두 1kg", "봉", 34_000, 10, 60, "스위스 워터 공법 디카페인", Shape.BAG, "DECAF", "#3f5e3a", "A-02"),
            p("yirgacheffe", "원두", "에티오피아 예가체프 500g", "봉", 26_000, 10, 8, "핸드드립·싱글오리진 메뉴용", Shape.BAG, "ETHIOPIA", "#b5532d", "A-03"),
            p("supremo", "원두", "콜롬비아 수프리모 1kg", "봉", 31_000, 10, 45, "콜드브루 전용 원두", Shape.BAG, "COLOMBIA", "#8a5a2b", "A-04"),
            p("santos", "원두", "브라질 산토스 1kg", "봉", 25_000, 10, 0, "고소한 맛의 블렌드 베이스", Shape.BAG, "BRAZIL", "#a0723c", "A-05"),
            p("milk", "유제품", "멸균우유 1L (12팩)", "박스", 21_600, 40, 180, "라떼·음료 기본 우유", Shape.CARTON, "MILK", "#1f6fb2", "R-01"),
            p("oat", "유제품", "오트 음료 1L (6팩)", "박스", 22_800, 15, 40, "우유 대체 음료", Shape.CARTON, "OAT", "#b38b3e", "R-02"),
            p("whipping", "유제품", "휘핑크림 1L", "팩", 9_800, 20, 12, "음료 토핑용 생크림", Shape.CARTON, "CREAM", "#d77fa1", "R-03"),
            p("condensed", "유제품", "연유 500g", "통", 4_500, 20, 70, "연유라떼·베트남 커피용", Shape.JAR, "연유", "#c9a227", "R-04"),
            p("vanilla", "시럽·소스", "바닐라 시럽 1L", "병", 12_000, 20, 90, "바닐라라떼용", Shape.BOTTLE, "VANILLA", "#d9a441", "B-01"),
            p("hazelnut", "시럽·소스", "헤이즐넛 시럽 1L", "병", 12_000, 20, 0, "헤이즐넛 아메리카노·라떼용", Shape.BOTTLE, "HAZELNUT", "#8b5a2b", "B-02"),
            p("caramel", "시럽·소스", "카라멜 소스 1.9kg", "병", 18_500, 10, 35, "카라멜 마키아토 드리즐", Shape.BOTTLE, "CARAMEL", "#c46f1b", "B-03"),
            p("choco-sauce", "시럽·소스", "초콜릿 소스 1.9kg", "병", 18_500, 10, 30, "모카·초코 음료용", Shape.BOTTLE, "CHOCO", "#5a3420", "B-04"),
            p("cane", "시럽·소스", "사탕수수 시럽 1L", "병", 8_900, 20, 55, "아이스 음료 기본 시럽", Shape.BOTTLE, "SUGAR", "#9aa63a", "B-05"),
            p("choco-powder", "파우더·차", "초코 파우더 1kg", "통", 15_800, 10, 40, "초코라떼 파우더", Shape.JAR, "CHOCO", "#6e3b25", "C-01"),
            p("matcha", "파우더·차", "말차 파우더 500g", "통", 23_000, 10, 7, "말차라떼용 제주 말차", Shape.JAR, "MATCHA", "#4f8a3c", "C-02"),
            p("sweetpotato", "파우더·차", "고구마 라떼 파우더 1kg", "통", 14_500, 10, 25, "겨울 시즌 메뉴", Shape.JAR, "고구마", "#8e4f8a", "C-03"),
            p("earlgrey", "파우더·차", "얼그레이 티백 (100입)", "박스", 16_000, 10, 30, "밀크티·아이스티 베이스", Shape.BOX, "EARL GREY", "#3d4a7a", "C-04"),
            p("chamomile", "파우더·차", "캐모마일 티백 (100입)", "박스", 16_000, 10, 22, "디카페인 허브티", Shape.BOX, "CHAMOMILE", "#c8a63a", "C-05"),
            p("lemon", "파우더·차", "레몬청 1kg", "통", 13_500, 10, 18, "레몬에이드·레몬티", Shape.JAR, "LEMON", "#d6b11f", "C-06"),
            p("ice-cup", "포장재", "아이스컵 16oz (1,000개)", "박스", 52_000, 20, 60, "PET 투명컵", Shape.CUP, "ICE 16oz", "#2f8fbf", "D-01"),
            p("hot-cup", "포장재", "핫컵 12oz (1,000개)", "박스", 48_000, 20, 55, "이중 종이컵", Shape.CUP, "HOT 12oz", "#b8452f", "D-02"),
            p("ice-lid", "포장재", "아이스컵 뚜껑 (1,000개)", "박스", 21_000, 20, 70, "16oz 돔 뚜껑", Shape.LID, "ICE LID", "#2f8fbf", "D-03"),
            p("hot-lid", "포장재", "핫컵 뚜껑 (1,000개)", "박스", 19_000, 20, 9, "12oz 마시는 구멍 뚜껑", Shape.LID, "HOT LID", "#4a4a4a", "D-04"),
            p("straw", "포장재", "종이 빨대 (5,000개)", "박스", 38_000, 10, 25, "8mm 종이 빨대", Shape.BOX, "STRAW", "#3a8f6b", "D-05"),
            p("sleeve", "포장재", "컵홀더 (1,000개)", "박스", 17_000, 10, 30, "핫컵 슬리브", Shape.BOX, "SLEEVE", "#9c6b3c", "D-06"),
            p("carrier", "포장재", "2구 캐리어 (500개)", "박스", 29_000, 10, 15, "펄프 캐리어", Shape.BOX, "CARRIER", "#7d7a6e", "D-07"),
            p("bag", "포장재", "종이 쇼핑백 (200개)", "박스", 24_000, 10, 18, "브랜드 쇼핑백", Shape.BOX, "BAG", "#051766", "D-08"),
            p("croissant", "베이커리", "냉동 크루아상 생지 (30입)", "박스", 33_000, 10, 40, "오븐 18분, 냉동 보관", Shape.PASTRY, "CROISSANT", "#c88a3a", "F-01"),
            p("bagel", "베이커리", "냉동 플레인 베이글 (20입)", "박스", 27_000, 10, 25, "해동 후 토스트", Shape.PASTRY, "BAGEL", "#b07b45", "F-02"),
            p("cheesecake", "베이커리", "뉴욕 치즈케이크 홀 (8조각)", "박스", 32_000, 5, 12, "냉동 보관, 해동 4시간", Shape.PASTRY, "CHEESE", "#e0b84f", "F-03"),
            p("cookie", "베이커리", "초코칩 쿠키 (24입)", "박스", 19_800, 10, 30, "개별 포장", Shape.PASTRY, "COOKIE", "#7a4a2a", "F-04"),
            p("geisha", "원두", "파나마 게이샤 200g", "봉", 42_000, 5, 14, "프리미엄 핸드드립 메뉴용", Shape.BAG, "GEISHA", "#7a4b8a", "A-06"),
            p("kenya", "원두", "케냐 AA 1kg", "봉", 33_000, 10, 28, "산미가 밝은 싱글오리진", Shape.BAG, "KENYA", "#a33b2d", "A-07"),
            p("guatemala", "원두", "과테말라 안티구아 1kg", "봉", 30_000, 10, 32, "초콜릿 향의 싱글오리진", Shape.BAG, "GUATEMALA", "#5c4632", "A-08"),
            p("dark-blend", "원두", "다크 블렌드 원두 1kg", "봉", 29_000, 20, 85, "진한 라떼용 강배전", Shape.BAG, "DARK", "#3a2418", "A-09"),
            p("light-blend", "원두", "라이트 블렌드 원두 1kg", "봉", 29_000, 15, 48, "산뜻한 아메리카노용 약배전", Shape.BAG, "LIGHT", "#c08a52", "A-10"),
            p("coldbrew-pack", "원두", "콜드브루 원액 1L (6팩)", "박스", 46_000, 10, 6, "공장에서 12시간 추출한 원액", Shape.CARTON, "COLD BREW", "#2c3e50", "A-11"),
            p("drip-bag", "원두", "하우스 드립백 (50입)", "박스", 32_000, 10, 26, "매장 판매용 드립백", Shape.BOX, "DRIP BAG", "#8a5a2b", "A-12"),
            p("lowfat-milk", "유제품", "저지방 우유 1L (12팩)", "박스", 22_400, 15, 45, "저지방 라떼용", Shape.CARTON, "LOW FAT", "#4a90c2", "R-05"),
            p("strawberry-base", "시럽·소스", "딸기 베이스 1kg", "통", 15_500, 10, 33, "딸기라떼·스무디용", Shape.JAR, "BERRY", "#d0455f", "B-06"),
            p("mango-base", "시럽·소스", "망고 베이스 1kg", "통", 15_500, 10, 24, "망고 스무디용", Shape.JAR, "MANGO", "#e39a2b", "B-07"),
            p("peach-syrup", "시럽·소스", "복숭아 시럽 1L", "병", 12_500, 10, 29, "아이스티·에이드용", Shape.BOTTLE, "PEACH", "#e58f6f", "B-08"),
            p("blacksugar", "시럽·소스", "흑당 시럽 1.3kg", "병", 14_800, 15, 11, "흑당라떼용", Shape.BOTTLE, "BROWN SUGAR", "#4b2e1e", "B-09"),
            p("whitechoco", "시럽·소스", "화이트초코 소스 1.9kg", "병", 18_900, 10, 21, "화이트모카용", Shape.BOTTLE, "WHITE", "#cdb894", "B-10"),
            p("vanilla-powder", "파우더·차", "바닐라 프라페 파우더 1kg", "통", 15_200, 10, 31, "프라페·쉐이크 베이스", Shape.JAR, "FRAPPE", "#d9b56a", "C-07"),
            p("yogurt-powder", "파우더·차", "요거트 파우더 1kg", "통", 15_900, 10, 27, "요거트 스무디용", Shape.JAR, "YOGURT", "#7fa8c9", "C-08"),
            p("grain-powder", "파우더·차", "미숫가루 1kg", "통", 12_800, 10, 19, "국산 곡물 라떼용", Shape.JAR, "미숫가루", "#a68a5b", "C-09"),
            p("grapefruit", "파우더·차", "자몽청 1kg", "통", 14_500, 10, 4, "자몽에이드·자몽티", Shape.JAR, "GRAPEFRUIT", "#e0654f", "C-10"),
            p("yuzu", "파우더·차", "유자청 1kg", "통", 13_900, 10, 23, "유자차·유자에이드", Shape.JAR, "YUZU", "#d8b02b", "C-11"),
            p("almond-croissant", "베이커리", "냉동 아몬드 크루아상 (20입)", "박스", 38_000, 10, 24, "해동 후 5분 데우기", Shape.PASTRY, "ALMOND", "#b5793a", "F-05"),
            p("plain-scone", "베이커리", "플레인 스콘 (20입)", "박스", 26_000, 10, 3, "버터 스콘, 냉동 보관", Shape.PASTRY, "SCONE", "#c79a5b", "F-06"),
            p("choco-muffin", "베이커리", "초코 머핀 (12입)", "박스", 21_000, 10, 0, "진한 초코, 개별 포장", Shape.PASTRY, "MUFFIN", "#4f2f22", "F-07"),
            p("blueberry-muffin", "베이커리", "블루베리 머핀 (12입)", "박스", 22_000, 10, 22, "블루베리 과육, 개별 포장", Shape.PASTRY, "BLUEBERRY", "#4b5c9a", "F-08"),
            p("salt-bread", "베이커리", "냉동 소금빵 생지 (30입)", "박스", 29_000, 15, 52, "오븐 15분, 냉동 보관", Shape.PASTRY, "SALT BREAD", "#d2a55b", "F-09"),
            p("ciabatta", "베이커리", "치아바타 (20입)", "박스", 24_000, 10, 28, "샌드위치용 빵", Shape.PASTRY, "CIABATTA", "#b8935a", "F-10"),
            p("tiramisu", "베이커리", "티라미수 컵케이크 (12입)", "박스", 39_000, 5, 16, "냉장 보관, 개별 컵", Shape.CUP, "TIRAMISU", "#6a4a35", "F-11"),
            p("choco-cake", "베이커리", "초코 케이크 홀 (8조각)", "박스", 31_000, 5, 11, "냉동 보관, 해동 4시간", Shape.PASTRY, "CHOCO", "#47281c", "F-12"),
            p("financier", "베이커리", "버터 휘낭시에 (24입)", "박스", 27_500, 10, 25, "선물 세트 구성 가능", Shape.PASTRY, "FINANCIER", "#c8923f", "F-13"),
            p("madeleine", "베이커리", "레몬 마들렌 (24입)", "박스", 26_500, 10, 18, "개별 포장", Shape.PASTRY, "MADELEINE", "#d8b455", "F-14"),
            p("napkin", "소모품", "매장용 냅킨 (10,000장)", "박스", 26_000, 10, 34, "디스펜서용", Shape.BOX, "NAPKIN", "#8d9aa5", "G-01"),
            p("gloves", "소모품", "위생장갑 (500매)", "박스", 9_500, 20, 62, "니트릴 M", Shape.BOX, "GLOVES", "#3f7fbf", "G-02"),
            p("stirrer", "소모품", "나무 스터러 (5,000개)", "박스", 18_000, 10, 27, "14cm", Shape.BOX, "STIRRER", "#b08d5b", "G-03"),
            p("cleaner", "소모품", "머신 세정제 900g", "통", 24_000, 10, 17, "에스프레소 머신 청소용", Shape.JAR, "CLEANER", "#4a6f8a", "G-04")
    );

    /** 데모 원가: 매장 공급가의 일정 비율 (100원 단위). 자체 공장에서 만드는 것이 사 오는 것보다 싸다 */
    static long costOf(Product product, boolean factory) {
        int percent = factory ? 58 : List.of("유제품", "원두").contains(product.category()) ? 78 : 70;
        return product.price() * percent / 100 / 100 * 100;
    }

    private static Product p(String key, String category, String name, String unit, long price, int hqMin, int hqStock,
                             String description, Shape shape, String label, String color, String location) {
        return new Product(key, category, name, unit, price, hqMin, hqStock, description, shape, label, color, location);
    }
}
