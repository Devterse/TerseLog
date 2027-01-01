package com.devterse.terselog.api.alert.controller;

import com.devterse.terselog.api.alert.constants.AlertType;
import com.devterse.terselog.api.alert.dto.response.AlertResponse;
import com.devterse.terselog.api.alert.entity.Alert;
import com.devterse.terselog.api.alert.service.AlertService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AlertControllerTest {

    @Mock AlertService service;
    @InjectMocks AlertController controller;

    @Test
    @DisplayName("날짜는 YYYY-MM-DD, 시각은 초 없이 HH:mm이고 날짜와 관계없는 알림이면 null이다")
    void list() throws Exception {
        given(service.getRecent()).willReturn(List.of(response(LocalDate.of(2027, 1, 14), LocalTime.of(9, 0)), response(null, null)));

        MockMvcBuilders.standaloneSetup(controller).build().perform(get("/api/v1/alerts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("n000"))
                .andExpect(jsonPath("$.data[0].type").value("SCHEDULE"))
                .andExpect(jsonPath("$.data[0].date").value("2027-01-14"))
                .andExpect(jsonPath("$.data[0].time").value("09:00"))
                .andExpect(jsonPath("$.data[1].date").isEmpty())
                .andExpect(jsonPath("$.data[1].time").isEmpty());
    }

    private static AlertResponse response(LocalDate date, LocalTime time) {
        return new AlertResponse(Alert.builder().type(AlertType.SCHEDULE).title("t").content("c").link("/")
                .eventDate(date).eventTime(time).build());
    }
}
