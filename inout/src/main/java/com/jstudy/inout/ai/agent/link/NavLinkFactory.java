package com.jstudy.inout.ai.agent.link;

import com.jstudy.inout.ai.agent.tool.AgentRole;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * 화면 이동 버튼을 만드는 유일한 곳. {@link AgentRoute}에 있고 그 역할이 갈 수 있는 화면만 만든다.
 * 맞지 않으면 빈 값을 준다 — 버튼 하나 때문에 답변이 실패하지 않게.
 */
@Component
public class NavLinkFactory {

    static final int MAX_LABEL_LENGTH = 20;
    /** 목록 결과에 붙이는 상세 버튼 수 */
    private static final int DETAILS = 3;

    /** 번호가 없는 화면 (목록·대시보드) */
    public Optional<NavLink> list(AgentRole role, AgentRoute route) {
        return create(role, route, null, route.getLabel(), null, ButtonKind.SECONDARY);
    }

    /** 번호가 있는 화면. subject는 무엇의 상세인지 (예: 원두 → "원두 재고 상세 보기"). 없으면 null */
    public Optional<NavLink> detail(AgentRole role, AgentRoute route, Object id, String subject) {
        return create(role, route, id, labelOf(subject, route.getLabel()), null, ButtonKind.SECONDARY);
    }

    /** 목록 화면 하나와, 앞쪽 몇 건의 상세 화면 */
    public <T> List<NavLink> listWithDetails(AgentRole role, AgentRoute list, AgentRoute detail, List<T> rows,
                                             Function<T, Object> id, Function<T, String> subject) {
        return Stream.concat(list(role, list).stream(),
                rows.stream().limit(DETAILS).flatMap(row -> detail(role, detail, id.apply(row), subject.apply(row)).stream())).toList();
    }

    /** 만든 초안을 확인하러 가는 버튼. 번호가 없는 화면이면 id는 null */
    public Optional<NavLink> draft(AgentRole role, AgentRoute route, Object id, String label, Map<String, Object> state) {
        return create(role, route, id, shorten(label, MAX_LABEL_LENGTH), state, ButtonKind.PRIMARY);
    }

    private Optional<NavLink> create(AgentRole role, AgentRoute route, Object id, String label,
                                     Map<String, Object> state, ButtonKind kind) {
        if (route.getRole() != role || route.needsId() != (id != null)) {
            return Optional.empty();
        }
        String path = route.getPath();
        if (id != null) {
            String number = String.valueOf(id);
            if (!number.matches("[1-9]\\d{0,18}")) {
                return Optional.empty();
            }
            path = path.replace(AgentRoute.ID, number);
        }
        return Optional.of(new NavLink(null, label, path, state, kind, route.getIcon()));
    }

    private static String labelOf(String subject, String label) {
        if (subject == null || subject.isBlank()) {
            return label;
        }
        return shorten(subject.strip(), MAX_LABEL_LENGTH - label.length() - 1) + " " + label;
    }

    private static String shorten(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1).stripTrailing() + "…";
    }
}
