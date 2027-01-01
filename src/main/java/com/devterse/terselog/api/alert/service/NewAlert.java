package com.devterse.terselog.api.alert.service;

import com.devterse.terselog.api.alert.constants.AlertType;
import com.devterse.terselog.api.user.entity.User;
import lombok.Builder;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 다른 도메인이 {@link AlertSender}에 보내 달라고 넘기는 알림 한 건. 문구는 보내는 쪽이 만든다.
 *
 * @param link      누르면 열 화면의 경로(/로 시작)
 * @param eventDate 알리는 일이 있는 날짜(한국 시간). 날짜와 관계없는 알림이면 null
 * @param eventTime 그 시각. 종일이거나 날짜가 없으면 null
 */
@Builder
public record NewAlert(User user, AlertType type, String title, String content, String link,
                       LocalDate eventDate, LocalTime eventTime, String mailSubject, String mailText) {
}
