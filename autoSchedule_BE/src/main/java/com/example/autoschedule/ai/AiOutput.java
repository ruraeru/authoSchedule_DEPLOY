package com.example.autoschedule.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * AI 가 돌려주는 JSON. 근무 한 건은 "일 staffId 파트id" 또는 "일 staffId HH:MM-HH:MM" 한 줄(rows)이다.
 * 근무마다 키를 다 쓰는 객체(약 40토큰)보다 5배쯤 짧아 생성 시간이 그만큼 준다. 줄을 읽는 곳은 AiSchedulePipeline.parseRow.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AiOutput(List<String> rows, String notes) {

    /** 한 줄을 읽은 결과. date 는 "YYYY-MM-DD" */
    public record AiShift(Long staffId, String date, String start, String end, String partId) {}
}
