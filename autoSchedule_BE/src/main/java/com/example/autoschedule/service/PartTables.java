package com.example.autoschedule.service;

import com.example.autoschedule.entity.Weekday;
import com.example.autoschedule.entity.WorkerAvailability;
import com.example.autoschedule.entity.WorkerMonthAvailability;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 알바생 한 사람의 가능 파트: 기본 주간 표와 달별 표.
 * "이 날짜에 이 사람이 설 수 있는 파트"는 반드시 {@link #on}(한 달 단위는 {@link #in})으로 읽는다.
 * 그 달 표가 있으면 기본 표는 보지 않는다. 휴무 요청은 여기서 다루지 않고 쓰는 쪽이 따로 막는다.
 */
public record PartTables(Map<Weekday, List<Long>> base, Map<YearMonth, Map<Weekday, List<Long>>> monthly) {

    public static final PartTables NONE = new PartTables(Map.of(), Map.of());

    /** 그 달에 적용되는 표(요일 → 파트 id) */
    public Map<Weekday, List<Long>> in(YearMonth month) {
        Map<Weekday, List<Long>> own = monthly.get(month);
        return own != null ? own : base;
    }

    /** 그 날짜에 설 수 있는 파트 id */
    public List<Long> on(LocalDate date) {
        return in(YearMonth.from(date)).getOrDefault(Weekday.of(date.getDayOfWeek()), List.of());
    }

    /** 저장된 행을 구성원 id 별로 묶는다. 직원의 고정 근무 행(파트 없음)은 건너뛴다. */
    public static Map<Long, PartTables> of(Collection<WorkerAvailability> rows, Collection<WorkerMonthAvailability> monthRows) {
        Map<Long, Map<Weekday, List<Long>>> base = new HashMap<>();
        for (WorkerAvailability r : rows) {
            if (r.getPart() != null) {
                base.computeIfAbsent(r.getWorker().getId(), k -> new EnumMap<>(Weekday.class))
                        .computeIfAbsent(r.getDayOfWeek(), k -> new ArrayList<>()).add(r.getPart().getId());
            }
        }
        Map<Long, Map<YearMonth, Map<Weekday, List<Long>>>> monthly = new HashMap<>();
        for (WorkerMonthAvailability r : monthRows) {
            // 표식 행도 달 표를 만든다: 칸이 없는 달은 "그 달은 불가"다
            Map<Weekday, List<Long>> table = monthly.computeIfAbsent(r.getWorker().getId(), k -> new HashMap<>())
                    .computeIfAbsent(YearMonth.parse(r.getTargetMonth()), k -> new EnumMap<>(Weekday.class));
            if (r.getPart() != null && r.getDayOfWeek() != null) {
                table.computeIfAbsent(r.getDayOfWeek(), k -> new ArrayList<>()).add(r.getPart().getId());
            }
        }
        Set<Long> ids = new HashSet<>(base.keySet());
        ids.addAll(monthly.keySet());
        Map<Long, PartTables> out = new HashMap<>();
        for (Long id : ids) {
            out.put(id, new PartTables(base.getOrDefault(id, Map.of()), monthly.getOrDefault(id, Map.of())));
        }
        return out;
    }
}
