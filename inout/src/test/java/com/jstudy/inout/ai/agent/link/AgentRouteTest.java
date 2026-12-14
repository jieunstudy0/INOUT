package com.jstudy.inout.ai.agent.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AgentRouteTest {

    private static final Path APP_JSX = Path.of("frontend/src/App.jsx");
    private static final Pattern ROUTE = Pattern.compile("<Route path=\"([^\"]+)\" element=\\{<(\\w+)");

    @Test
    @DisplayName("안내할 화면은 모두 프론트(App.jsx)에 실제로 있다. 다른 화면으로 넘기기만 하는 경로는 쓰지 않는다")
    void everyRouteExistsInFrontend() throws Exception {
        assumeTrue(Files.exists(APP_JSX), "프론트 코드가 없는 곳(도커 빌드 등)에서는 건너뛴다");
        Set<String> screens = new HashSet<>();
        Matcher m = ROUTE.matcher(Files.readString(APP_JSX));
        while (m.find()) {
            if (!"Navigate".equals(m.group(2))) {
                String path = m.group(1).startsWith("/") ? m.group(1) : "/owner/" + m.group(1);   // 점주 화면은 /owner 안쪽에 적혀 있다
                screens.add(path.replaceAll(":\\w+", "{id}"));
            }
        }

        assertThat(AgentRoute.values()).allSatisfy(route -> assertThat(screens).as(route.name()).contains(route.getPath()));
    }

    @Test
    @DisplayName("경로 앞머리와 역할이 맞고, 문구는 동사로 끝나며 20자 안이다")
    void routeMatchesRoleAndLabelRule() {
        assertThat(AgentRoute.values()).allSatisfy(route -> {
            String prefix = switch (route.getRole()) {
                case ADMIN -> "/admin/";
                case OWNER -> "/owner/";
                case EMPLOYEE -> "/emp/";
            };
            assertThat(route.getPath()).startsWith(prefix);
            assertThat(route.getLabel()).matches(".*(보기|하기)").hasSizeLessThanOrEqualTo(NavLinkFactory.MAX_LABEL_LENGTH);
        });
    }
}
