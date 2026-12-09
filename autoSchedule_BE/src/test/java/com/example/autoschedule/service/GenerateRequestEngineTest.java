package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class GenerateRequestEngineTest {

    @Test
    void defaultsToRuleAndAcceptsAi() {
        ScheduleDto.GenerateRequest r = new ScheduleDto.GenerateRequest();
        assertThat(r.engineValue()).isEqualTo("RULE");
        r.setEngine("AI");
        assertThat(r.engineValue()).isEqualTo("AI");
        r.setEngine(null);
        assertThat(r.engineValue()).isEqualTo("RULE");
    }

    @Test
    void unknownEngineIsBadRequest() {
        ScheduleDto.GenerateRequest r = new ScheduleDto.GenerateRequest();
        r.setEngine("GPT");
        Throwable t = catchThrowable(r::engineValue);
        assertThat(t).isInstanceOf(ApiException.class);
        assertThat(((ApiException) t).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(t.getMessage()).isEqualTo("생성 방식 값이 올바르지 않습니다. (RULE | AI)");
    }
}
