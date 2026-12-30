package com.jstudy.inout.common.alert;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * ERROR 기록이 생기면 슬랙으로 알린다. 이 프로젝트에서 ERROR는 "사람이 봐야 하는 문제"에만 쓰고,
 * 잔액 부족 같은 정상 거절은 WARN·INFO로 남긴다(GlobalExceptionHandler). 그래서 알릴 곳마다 코드를 넣지 않아도 된다.
 *
 * <ul>
 *   <li>같은 오류는 처음 한 번만 바로 보내고, 10분 동안 더 난 횟수는 모아서 한 번 보낸다.</li>
 *   <li>기록에 채워 넣은 값과 예외의 글은 보내지 않는다. 이메일이나 입력한 내용이 섞일 수 있다.
 *       자세한 내용은 함께 보내는 요청 번호로 서버 기록에서 찾는다.</li>
 * </ul>
 */
@Component
public class SlackErrorAlert {

    static final Duration WINDOW = Duration.ofMinutes(10);
    /** 서로 다른 오류가 한꺼번에 쏟아져도 알림이 넘치지 않게, 이보다 많으면 하나로 묶는다 */
    static final int MAX_KINDS = 20;

    private static final String APP = "com.jstudy.inout";
    /** 우리 코드 밖에서 처리되지 않은 오류를 남기는 곳: 필터(톰캣), 예약 작업, 비동기 작업 */
    private static final List<String> SOURCES = List.of(APP, "org.apache.catalina.core",
            "org.springframework.scheduling", "org.springframework.aop.interceptor");
    private static final String OTHERS = "그 밖의 오류 (종류가 많아 묶었습니다)";
    private static final Pattern SAFE_PATH = Pattern.compile("[A-Za-z][A-Za-z-]{0,30}|\\d{1,19}");
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Seoul"));

    private final boolean enabled;
    private final Consumer<String> slack;
    private final InstantSource clock;
    /** 요청을 처리하는 스레드가 슬랙을 기다리지 않게 따로 보낸다 */
    private final ScheduledExecutorService worker;
    private final Map<String, Repeat> repeats = new LinkedHashMap<>();
    private final Appender appender = new Appender();

    @Autowired
    public SlackErrorAlert(SlackClient client) {
        this(client.isReady(), client::send, InstantSource.system(), client.isReady() ? newWorker() : null);
        if (enabled) {
            worker.scheduleWithFixedDelay(this::sendRepeats, 1, 1, TimeUnit.MINUTES);
        }
    }

    SlackErrorAlert(boolean enabled, Consumer<String> slack, InstantSource clock, ScheduledExecutorService worker) {
        this.enabled = enabled;
        this.slack = slack;
        this.clock = clock;
        this.worker = worker;
        if (enabled) {
            appender.start();
            rootLogger().addAppender(appender);
        }
    }

    /** 켜질 때마다 한 번 보낸다. 알림이 되는지 확인하고, 모르는 사이에 다시 켜진 것도 알 수 있다. */
    @EventListener(ApplicationReadyEvent.class)
    public void started() {
        if (enabled) {
            send("✅ INOUT 서버가 켜졌습니다. 확인이 필요한 오류가 나면 여기로 알립니다.");
        }
    }

    @PreDestroy
    void stop() throws InterruptedException {
        if (enabled) {
            rootLogger().detachAppender(appender);
            appender.stop();
            if (worker != null) {
                worker.shutdown();
                worker.awaitTermination(3, TimeUnit.SECONDS);
            }
        }
    }

    void sendRepeats() {
        List<String> messages = new ArrayList<>();
        synchronized (repeats) {
            Instant now = clock.instant();
            repeats.values().removeIf(repeat -> {
                if (now.isBefore(repeat.since.plus(WINDOW))) {
                    return false;
                }
                if (repeat.count == 0) {
                    return true;   // 10분 동안 다시 나지 않았다. 다음에 나면 새 오류로 바로 알린다
                }
                messages.add("🔁 같은 오류가 " + WINDOW.toMinutes() + "분 동안 " + repeat.count + "번 더 났습니다: " + repeat.title);
                repeat.since = now;
                repeat.count = 0;
                return false;
            });
        }
        messages.forEach(this::send);
    }

    private void onError(ILoggingEvent event) {
        String title = title(event);
        String key = title + "@" + place(event);
        synchronized (repeats) {
            if (!repeats.containsKey(key) && repeats.size() >= MAX_KINDS) {
                key = OTHERS;
                title = OTHERS;
            }
            Repeat repeat = repeats.get(key);
            if (repeat != null) {
                repeat.count++;
                return;
            }
            repeats.put(key, new Repeat(title, clock.instant()));
        }
        send(message(title, event));
    }

    private void send(String text) {
        if (worker == null) {
            slack.accept(text);
            return;
        }
        try {
            worker.execute(() -> slack.accept(text));
        } catch (RejectedExecutionException ignored) {
            // 서버가 꺼지는 중이다. 서버 기록에는 남아 있다
        }
    }

    private static String message(String title, ILoggingEvent event) {
        Map<String, String> request = event.getMDCPropertyMap();
        String traceId = request.getOrDefault("traceId", "").replaceAll("[^A-Za-z0-9-]", "");
        List<String> lines = new ArrayList<>();
        lines.add("🚨 *" + title + "*");
        lines.add("• 코드: " + escape(place(event)));
        if (!traceId.isEmpty()) {
            lines.add("• 요청: " + escape(request.getOrDefault("method", "")) + " " + safePath(request.getOrDefault("uri", "")));
            lines.add("• 요청 번호: `" + traceId.substring(0, Math.min(40, traceId.length())) + "`"
                    + number(" · 사용자 ", request.get("userId")) + number(" · 매장 ", request.get("storeId")));
        }
        lines.add("• 시각: " + TIME.format(Instant.ofEpochMilli(event.getTimeStamp())));
        return String.join("\n", lines);
    }

    /** 우리 코드의 기록은 값을 채우기 전의 글("... orderId={}")을 쓴다. 다른 곳의 기록은 글에 값이 섞여 있어 오류 종류만 쓴다. */
    private static String title(ILoggingEvent event) {
        String text = event.getLoggerName().startsWith(APP)
                ? event.getMessage().replace("{}", "…").strip().replaceAll("[:,]$", "")
                : "처리되지 않은 오류";
        IThrowableProxy cause = rootCause(event);
        return escape(cause == null ? text : text + " (" + simpleName(cause.getClassName()) + ")");
    }

    /** 오류가 난 우리 코드의 위치. 가장 안쪽 원인부터 찾고, 없으면 기록을 남긴 클래스 */
    private static String place(ILoggingEvent event) {
        String found = null;
        for (IThrowableProxy e = event.getThrowableProxy(); e != null; e = e.getCause()) {
            for (StackTraceElementProxy frame : e.getStackTraceElementProxyArray()) {
                StackTraceElement at = frame.getStackTraceElement();
                if (at.getClassName().startsWith(APP) && at.getLineNumber() > 0) {
                    found = simpleName(at.getClassName()) + "." + at.getMethodName() + ":" + at.getLineNumber();
                    break;
                }
            }
        }
        return found != null ? found : simpleName(event.getLoggerName());
    }

    private static IThrowableProxy rootCause(ILoggingEvent event) {
        IThrowableProxy cause = event.getThrowableProxy();
        while (cause != null && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    /** 주소에 이메일이나 임시 번호가 들어 있을 수 있어, 영어 단어와 숫자가 아닌 부분은 가린다 */
    private static String safePath(String uri) {
        return Stream.of(uri.split("/")).limit(12)
                .map(part -> part.isEmpty() || SAFE_PATH.matcher(part).matches() ? part : "…")
                .collect(Collectors.joining("/"));
    }

    private static String number(String label, String value) {
        return value != null && value.matches("\\d+") ? label + value : "";
    }

    private static String simpleName(String className) {
        return className.substring(className.lastIndexOf('.') + 1);
    }

    /** 슬랙이 링크나 전체 호출({@code <!channel>})로 읽는 글자를 바꾼다 */
    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static Logger rootLogger() {
        return ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(Logger.ROOT_LOGGER_NAME);
    }

    private static ScheduledExecutorService newWorker() {
        return Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "inout-slack");
            thread.setDaemon(true);
            return thread;
        });
    }

    private final class Appender extends UnsynchronizedAppenderBase<ILoggingEvent> {
        @Override
        protected void append(ILoggingEvent event) {
            if (event.getLevel().isGreaterOrEqual(Level.ERROR) && SOURCES.stream().anyMatch(event.getLoggerName()::startsWith)) {
                onError(event);
            }
        }
    }

    private static final class Repeat {
        private final String title;
        private Instant since;
        private int count;

        private Repeat(String title, Instant since) {
            this.title = title;
            this.since = since;
        }
    }
}
