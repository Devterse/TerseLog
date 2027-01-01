package com.devterse.terselog.api.alert.service;

/** 알림 메일 한 통 */
record AlertMail(Long alertId, Long userId, String to, String subject, String text) {
}
