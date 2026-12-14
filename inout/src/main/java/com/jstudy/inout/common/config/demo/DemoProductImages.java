package com.jstudy.inout.common.config.demo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 데모 상품 그림(SVG)을 업로드 폴더에 만든다. 실제 상품 사진이 아니라 종류별 단순한 그림이다.
 * 파일 이름이 고정이라 데모 데이터를 다시 만들 때마다 같은 파일을 덮어쓴다.
 */
@Slf4j
@Component
@Profile({"local", "demo", "dev"})
public class DemoProductImages {

    /** 그림 모양 */
    public enum Shape { BAG, CARTON, BOTTLE, JAR, CUP, LID, BOX, PASTRY }

    @Value("${app.upload.path:./uploads}")
    private String uploadDir;

    /**
     * @param key   파일 이름에 쓸 짧은 영문 키 (예: "house-blend")
     * @param label 그림 아래에 들어갈 짧은 글자
     * @param color 주 색 (#rrggbb)
     * @return 화면에서 쓰는 경로 (/uploads/demo-xxx.svg). 파일을 못 쓰면 null (사진 없음으로 보인다)
     */
    public String write(String key, Shape shape, String label, String color) {
        String fileName = "demo-" + key + ".svg";
        try {
            Path root = Paths.get(uploadDir).toAbsolutePath().normalize();
            Files.createDirectories(root);
            Files.writeString(root.resolve(fileName), svg(shape, label, color), StandardCharsets.UTF_8);
            return "/uploads/" + fileName;
        } catch (IOException e) {
            // 데모 그림이 없어도 화면은 기본 상품 그림으로 보인다. 원인만 남긴다.
            log.warn("[데모 데이터] 상품 그림을 쓰지 못했습니다: {} ({})", fileName, e.getMessage());
            return null;
        }
    }

    private static String svg(Shape shape, String label, String color) {
        String light = color + "22";
        String body = switch (shape) {
            case BAG -> """
                    <path d="M118 70 h164 l18 34 v196 a14 14 0 0 1 -14 14 h-172 a14 14 0 0 1 -14 -14 v-196 z" fill="%1$s"/>
                    <path d="M118 70 h164 l18 34 h-200 z" fill="#00000022"/>
                    <circle cx="200" cy="190" r="44" fill="#ffffff" opacity=".92"/>
                    <ellipse cx="200" cy="190" rx="18" ry="26" fill="%1$s" transform="rotate(25 200 190)"/>
                    <path d="M192 168 q14 22 0 44" stroke="#ffffff" stroke-width="4" fill="none" transform="rotate(25 200 190)"/>
                    """;
            case CARTON -> """
                    <path d="M140 110 l30 -40 h60 l30 40 v200 a10 10 0 0 1 -10 10 h-100 a10 10 0 0 1 -10 -10 z" fill="#ffffff" stroke="%1$s" stroke-width="6"/>
                    <path d="M140 110 h120 v70 h-120 z" fill="%1$s"/>
                    <rect x="185" y="52" width="30" height="20" rx="3" fill="%1$s"/>
                    """;
            case BOTTLE -> """
                    <rect x="178" y="48" width="44" height="26" rx="6" fill="#333a4d"/>
                    <path d="M170 74 h60 v30 q34 18 34 58 v136 a14 14 0 0 1 -14 14 h-100 a14 14 0 0 1 -14 -14 v-136 q0 -40 34 -58 z" fill="%1$s"/>
                    <rect x="150" y="180" width="100" height="70" rx="8" fill="#ffffff" opacity=".9"/>
                    """;
            case JAR -> """
                    <rect x="138" y="80" width="124" height="34" rx="8" fill="#333a4d"/>
                    <rect x="128" y="110" width="144" height="200" rx="18" fill="%1$s"/>
                    <rect x="146" y="170" width="108" height="70" rx="8" fill="#ffffff" opacity=".9"/>
                    """;
            case CUP -> """
                    <path d="M132 96 h136 l-18 214 a12 12 0 0 1 -12 10 h-76 a12 12 0 0 1 -12 -10 z" fill="#ffffff" stroke="%1$s" stroke-width="6"/>
                    <rect x="124" y="84" width="152" height="18" rx="6" fill="%1$s"/>
                    <path d="M142 170 h116 l-6 70 h-104 z" fill="%1$s" opacity=".85"/>
                    """;
            case LID -> """
                    <ellipse cx="200" cy="220" rx="110" ry="34" fill="%1$s"/>
                    <path d="M120 214 q80 -110 160 0 z" fill="%1$s" opacity=".75"/>
                    <ellipse cx="200" cy="150" rx="22" ry="8" fill="#ffffff" opacity=".8"/>
                    """;
            case BOX -> """
                    <path d="M100 130 l100 -46 l100 46 v140 l-100 46 l-100 -46 z" fill="%1$s"/>
                    <path d="M100 130 l100 46 l100 -46 l-100 -46 z" fill="#ffffff" opacity=".35"/>
                    <path d="M200 176 v140" stroke="#00000033" stroke-width="4"/>
                    """;
            case PASTRY -> """
                    <path d="M90 230 q110 -150 220 0 q-40 40 -110 40 q-70 0 -110 -40 z" fill="%1$s"/>
                    <path d="M140 200 q60 -60 120 0" stroke="#ffffff" stroke-width="8" fill="none" opacity=".55"/>
                    <path d="M120 222 q80 -50 160 0" stroke="#ffffff" stroke-width="6" fill="none" opacity=".4"/>
                    """;
        };
        return """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 400 400">
                  <rect width="400" height="400" fill="%2$s"/>
                  %3$s
                  <text x="200" y="370" text-anchor="middle" font-family="Malgun Gothic, Apple SD Gothic Neo, sans-serif"
                        font-size="26" font-weight="700" fill="#333a4d">%4$s</text>
                </svg>
                """.formatted(color, light, body.formatted(color), escape(label));
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
