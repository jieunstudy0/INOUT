package com.jstudy.inout.notification.push;

import java.util.Map;

/**
 * 휴대폰으로 보내 달라는 이벤트. 알림이 DB에 저장된 뒤에만 보낸다.
 *
 * @param linkByUser 받는 사람마다 눌렀을 때 열 화면
 */
public record PushEvent(String title, String message, Map<Long, String> linkByUser) {
}
