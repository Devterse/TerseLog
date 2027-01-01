package com.devterse.terselog.api.schedule.controller;

import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.schedule.dto.request.NotificationSettingEdit;
import com.devterse.terselog.api.schedule.dto.response.NotificationResponse;
import com.devterse.terselog.api.schedule.dto.response.NotificationSettingResponse;
import com.devterse.terselog.api.schedule.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.devterse.terselog.api.schedule.constants.NotificationCode.*;

@Tag(name = "알림", description = "내 일정 알림과 알림 설정")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    @Operation(summary = "최근 알림", description = "최근 것부터 30개. 오래된 알림은 지워진다.")
    public ResponseEntity<ResponseDto<List<NotificationResponse>>> getRecent() {
        return ResponseDto.of(NOTIFICATION_RETRIEVED, notificationService.getRecent()).toResponseEntity();
    }

    @GetMapping("/unread-count")
    @Operation(summary = "읽지 않은 알림 수")
    public ResponseEntity<ResponseDto<Long>> countUnread() {
        return ResponseDto.of(NOTIFICATION_RETRIEVED, notificationService.countUnread()).toResponseEntity();
    }

    @PatchMapping("/{notificationId}/read")
    @Operation(summary = "알림 읽음", description = "이미 읽었거나 없는 알림이어도 성공한다.")
    public ResponseEntity<ResponseDto<Void>> read(@PathVariable Long notificationId) {
        notificationService.read(notificationId);
        return ResponseDto.of(NOTIFICATION_READ).toResponseEntity();
    }

    @PatchMapping("/read")
    @Operation(summary = "알림 모두 읽음")
    public ResponseEntity<ResponseDto<Void>> readAll() {
        notificationService.readAll();
        return ResponseDto.of(NOTIFICATION_READ).toResponseEntity();
    }

    @GetMapping("/settings")
    @Operation(summary = "알림 설정 조회", description = "site는 사이트 안 알림, email은 이메일 알림. 처음에는 둘 다 켜져 있다.")
    public ResponseEntity<ResponseDto<NotificationSettingResponse>> getSetting() {
        return ResponseDto.of(NOTIFICATION_SETTING_RETRIEVED, notificationService.getSetting()).toResponseEntity();
    }

    @PutMapping("/settings")
    @Operation(summary = "알림 설정 변경")
    public ResponseEntity<ResponseDto<Void>> updateSetting(@Valid @RequestBody NotificationSettingEdit request) {
        notificationService.editSetting(request);
        return ResponseDto.of(NOTIFICATION_SETTING_UPDATED).toResponseEntity();
    }
}
