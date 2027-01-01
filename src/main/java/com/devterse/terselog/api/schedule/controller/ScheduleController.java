package com.devterse.terselog.api.schedule.controller;

import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.schedule.dto.request.ScheduleSave;
import com.devterse.terselog.api.schedule.dto.response.ScheduleResponse;
import com.devterse.terselog.api.schedule.service.ScheduleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

import static com.devterse.terselog.api.schedule.constants.ScheduleCode.*;

@Tag(name = "일정", description = "내 일정. 본인 것만 보고 바꿀 수 있다(남의 것은 404). 날짜와 시각은 한국 시간이다.")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/schedules")
public class ScheduleController {

    private final ScheduleService scheduleService;

    @GetMapping
    @Operation(summary = "기간 안의 일정", description = "from~to(YYYY-MM-DD, 양 끝 포함, 최대 100일)의 일정을 날짜 순으로 준다. 반복 일정은 열리는 날마다 하나씩 있다.")
    public ResponseEntity<ResponseDto<List<ScheduleResponse>>> getBetween(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        return ResponseDto.of(SCHEDULE_RETRIEVED, scheduleService.getBetween(from, to)).toResponseEntity();
    }

    @PostMapping
    @Operation(summary = "일정 추가", description = "time이 null이면 종일이다. 종일 일정의 알림은 DAY_OF·ONE_DAY(오전 9시), 시각이 있으면 TEN_MINUTES·ONE_HOUR·ONE_DAY. data는 새 일정 id.")
    public ResponseEntity<ResponseDto<Long>> save(@Valid @RequestBody ScheduleSave request) {
        return ResponseDto.of(SCHEDULE_CREATED, scheduleService.save(request)).toResponseEntity();
    }

    @PutMapping("/{scheduleId}")
    @Operation(summary = "일정 수정", description = "반복 일정은 모든 날이 함께 바뀐다. date는 처음 열리는 날이다.")
    public ResponseEntity<ResponseDto<Void>> update(@PathVariable Long scheduleId, @Valid @RequestBody ScheduleSave request) {
        scheduleService.edit(scheduleId, request);
        return ResponseDto.of(SCHEDULE_UPDATED).toResponseEntity();
    }

    @DeleteMapping("/{scheduleId}")
    @Operation(summary = "일정 삭제", description = "반복 일정은 모든 날이 함께 지워진다.")
    public ResponseEntity<ResponseDto<Void>> delete(@PathVariable Long scheduleId) {
        scheduleService.delete(scheduleId);
        return ResponseDto.of(SCHEDULE_DELETED).toResponseEntity();
    }
}
