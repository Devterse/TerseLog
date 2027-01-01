package com.devterse.terselog.api.schedule.controller;

import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import com.devterse.terselog.api.schedule.constants.ReminderLead;
import com.devterse.terselog.api.schedule.constants.ScheduleRepeat;
import com.devterse.terselog.api.schedule.dto.request.ScheduleSave;
import com.devterse.terselog.api.schedule.dto.response.ScheduleResponse;
import com.devterse.terselog.api.schedule.entity.Schedule;
import com.devterse.terselog.api.schedule.recurrence.Recurrence;
import com.devterse.terselog.api.schedule.service.ScheduleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ScheduleControllerTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 14);

    @Mock ScheduleService service;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ScheduleController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    @DisplayName("날짜는 YYYY-MM-DD, 시각은 HH:mm으로 주고받고 등록은 201과 새 id를 준다")
    void create() throws Exception {
        given(service.save(any(ScheduleSave.class))).willReturn(7L);

        mockMvc.perform(post("/api/v1/schedules").contentType(MediaType.APPLICATION_JSON).content("""
                        {"title":" 치과 ","memo":"","date":"2027-01-14","time":"09:30","repeat":"WEEKLY","reminders":["ONE_HOUR","ONE_DAY"]}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("s001"))
                .andExpect(jsonPath("$.data").value(7));
        verify(service).save(argThat(r -> r.getTitle().equals("치과")
                && r.toRecurrence().equals(new Recurrence(DAY, LocalTime.of(9, 30), ScheduleRepeat.WEEKLY))
                && r.getReminders().equals(Set.of(ReminderLead.ONE_HOUR, ReminderLead.ONE_DAY))));
    }

    @Test
    @DisplayName("응답의 시각은 초 없이 HH:mm이고 종일이면 null이다")
    void list() throws Exception {
        given(service.getBetween(DAY, DAY)).willReturn(List.of(response(null), response(LocalTime.of(9, 0))));

        mockMvc.perform(get("/api/v1/schedules").param("from", "2027-01-14").param("to", "2027-01-14"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].time").isEmpty())
                .andExpect(jsonPath("$.data[0].date").value("2027-01-14"))
                .andExpect(jsonPath("$.data[1].time").value("09:00"));
    }

    private static ScheduleResponse response(LocalTime time) {
        return new ScheduleResponse(Schedule.builder().title("t").memo("").recurrence(new Recurrence(DAY, time, ScheduleRepeat.NONE))
                .reminders(Set.of()).now(LocalDateTime.of(2027, 1, 1, 0, 0)).build(), DAY);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"title\":\" \",\"memo\":\"\",\"date\":\"2027-01-14\",\"repeat\":\"NONE\",\"reminders\":[]}",
            "{\"title\":\"t\",\"memo\":\"\",\"repeat\":\"NONE\",\"reminders\":[]}",
            "{\"title\":\"t\",\"memo\":\"\",\"date\":\"2027-01-14\",\"repeat\":\"NONE\"}",
            "{\"title\":\"t\",\"memo\":\"\",\"date\":\"2027-02-30\",\"repeat\":\"NONE\",\"reminders\":[]}",
            "{\"title\":\"t\",\"memo\":\"\",\"date\":\"2027-01-14\",\"repeat\":\"HOURLY\",\"reminders\":[]}",
            "{\"title\":\"t\",\"memo\":\"\",\"date\":\"2027-01-14\",\"repeat\":\"NONE\",\"reminders\":[null]}"})
    @DisplayName("빠졌거나 잘못된 값은 저장하지 않고 400이다")
    void update_invalid(String body) throws Exception {
        mockMvc.perform(put("/api/v1/schedules/7").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("조회 기간이 없거나 날짜가 아니면 400이다")
    void list_invalidRange() throws Exception {
        mockMvc.perform(get("/api/v1/schedules")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/schedules").param("from", "x").param("to", "2027-01-14")).andExpect(status().isBadRequest());
    }
}
