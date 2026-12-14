package com.jstudy.inout.ai.agent.link;

import com.jstudy.inout.ai.agent.dto.AgentDraft;
import com.jstudy.inout.ai.agent.tool.DraftInfo;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 답변 하나를 만드는 동안 모은 화면 이동 버튼. 번호(L1, L2 …)를 붙이고 마지막에 순서를 정한다.
 * AI는 본문에 [[link:L1]]을 적어 순서만 정할 수 있다. 없는 번호는 버린다.
 */
public class AnswerLinks {

    private static final Pattern TOKEN = Pattern.compile("\\[\\[\\s*link\\s*:\\s*([^\\]]*?)\\s*]]", Pattern.CASE_INSENSITIVE);

    private final List<NavLink> links = new ArrayList<>();
    private final List<AgentDraft> drafts = new ArrayList<>();

    /** 번호를 붙여 돌려준다. 같은 화면이 이미 있으면 그 번호를 다시 쓴다 */
    public List<NavLink> add(List<NavLink> found) {
        return found.stream().map(this::number).distinct().toList();
    }

    public NavLink add(DraftInfo draft) {
        NavLink review = number(draft.reviewLink());
        drafts.add(new AgentDraft(draft.type(), draft.summary(), review.id()));
        return review;
    }

    public List<AgentDraft> drafts() {
        return List.copyOf(drafts);
    }

    public boolean isEmpty() {
        return links.isEmpty();
    }

    /** 초안 확인 → 본문에서 말한 순서 → 나머지 */
    public List<NavLink> ordered(String answer) {
        Set<NavLink> ordered = new LinkedHashSet<>();
        links.stream().filter(l -> l.kind() == ButtonKind.PRIMARY).forEach(ordered::add);
        Matcher matcher = TOKEN.matcher(answer);
        while (matcher.find()) {
            String id = matcher.group(1);
            links.stream().filter(l -> l.id().equalsIgnoreCase(id)).forEach(ordered::add);
        }
        ordered.addAll(links);
        return List.copyOf(ordered);
    }

    /** 사용자가 보는 본문. 토큰과 토큰이 남긴 빈칸을 지운다 */
    public static String withoutTokens(String answer) {
        return TOKEN.matcher(answer).replaceAll("")
                .replaceAll("[ \\t]{2,}", " ")
                .replaceAll("[ \\t]+(?=[\\n.,!?])", "")
                .replaceAll("\\n{3,}", "\n\n")
                .strip();
    }

    private NavLink number(NavLink link) {
        for (NavLink known : links) {
            if (known.path().equals(link.path()) && Objects.equals(known.state(), link.state()) && known.kind() == link.kind()) {
                return known;
            }
        }
        NavLink numbered = link.withId("L" + (links.size() + 1));
        links.add(numbered);
        return numbered;
    }
}
