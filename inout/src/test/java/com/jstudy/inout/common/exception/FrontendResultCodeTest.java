package com.jstudy.inout.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 화면은 resultCode 이름(문자열)으로 동작을 나눈다. ErrorCode 상수 이름만 바꾸면 자바는 컴파일되지만
 * 화면 동작은 오류 없이 사라지므로, 화면이 쓰는 이름이 모두 ErrorCode에 있는지 검사한다.
 */
class FrontendResultCodeTest {

    private static final Path FRONTEND = Path.of("frontend", "src");
    private static final Pattern QUOTED_CODE = Pattern.compile("'([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+)'");
    private static final Pattern ACTION_BLOCK =
            Pattern.compile("const RESULT_CODE_ACTIONS = \\{(.*?)\\n};", Pattern.DOTALL);
    private static final Pattern ACTION_KEY = Pattern.compile("(?m)^\\s*([A-Z][A-Z0-9_]+):");

    @Test
    @DisplayName("화면이 쓰는 resultCode는 모두 ErrorCode에 있다")
    void everyCodeUsedByFrontendExists() throws IOException {
        Set<String> used = codesUsedByFrontend();
        Set<String> defined = Arrays.stream(ErrorCode.values()).map(Enum::name).collect(Collectors.toSet());

        // 찾는 방법이 망가져 아무것도 못 찾은 채 통과하지 않게, 쓰는 모양마다 하나씩 확인한다
        assertThat(used).contains("ORDER_CHANGED", "INSUFFICIENT_BALANCE", "DUPLICATE_ORDER_DRAFT",
                "EMAIL_NOT_VERIFIED", "STORE_STOCK_SHORTAGE");
        assertThat(defined).containsAll(used);
    }

    private Set<String> codesUsedByFrontend() throws IOException {
        Set<String> codes = new TreeSet<>();
        try (Stream<Path> files = Files.walk(FRONTEND)) {
            for (Path file : files.filter(p -> p.toString().matches(".*\\.jsx?")).toList()) {
                String source = Files.readString(file);
                boolean codeList = file.endsWith(Path.of("utils", "resultCodes.js"));
                source.lines()
                        .filter(line -> codeList || line.contains("resultCode") || line.contains("handledCodes"))
                        .forEach(line -> addAll(codes, QUOTED_CODE.matcher(line)));
                Matcher actions = ACTION_BLOCK.matcher(source);
                if (actions.find()) {
                    addAll(codes, ACTION_KEY.matcher(actions.group(1)));
                }
            }
        }
        return codes;
    }

    private void addAll(Set<String> codes, Matcher matcher) {
        while (matcher.find()) {
            codes.add(matcher.group(1));
        }
    }
}
