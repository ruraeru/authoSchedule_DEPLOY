package com.example.autoschedule.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 대타 요청. 알바생 쪽(Mine, CreateRequest)과 사장님 쪽(Pending, ApproveRequest). */
public class CoverRequestDto {

    public record CreateRequest(
            @NotBlank @Size(max = 36) String shiftId,
            @Size(max = 100, message = "사유는 100자까지 쓸 수 있습니다.") String reason) {}

    /** 알바생이 보는 본인 요청. shiftId 는 열린 요청일 때만 있다. status: OPEN | APPROVED | DECLINED | CLOSED */
    public record Mine(Long id, String shiftId, String date, String summary, String reason, String status, String createdAt) {}

    /** blocked 가 null 이면 넘겨받을 수 있고, 아니면 못 받는 이유다 */
    public record Candidate(Long id, String name, String blocked) {}

    /** 사장님이 보는 열린 요청 */
    public record Pending(Long id, Long staffId, String staffName, String date, String start, String end, String summary,
                          String reason, String createdAt, List<Candidate> candidates) {}

    public record ApproveRequest(@NotNull Long staffId) {}
}
