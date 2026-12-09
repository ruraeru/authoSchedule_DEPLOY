package com.example.autoschedule.ai;

import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Weekday;
import com.example.autoschedule.service.PartTables;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI 생성에 필요한 데이터의 불변 스냅샷. DB 트랜잭션 안에서 만든 뒤에는 엔티티를 건드리지 않으므로,
 * 수 분 걸리는 외부 호출 동안 DB 연결을 잡고 있지 않는다. 시각은 자정 기준 분(자정을 넘는 종료는 1440 이상).
 */
public record AiContext(
        Long storeId,
        Store.Scale scale,
        YearMonth month,
        Map<Long, StaffInfo> staff,
        Map<Long, PartInfo> parts,
        Map<Weekday, DayHours> hours,
        List<DemandInfo> demand,
        Schedule.WeeklyHolidayPay weeklyHolidayPay,
        Schedule.Priority priority,
        boolean fillContractHours) {

    public record StaffInfo(long id, String name, boolean fullTime, boolean minor, int hourlyWage, String title,
                            Integer contractWeeklyHours, Integer minWeeklyHours, Integer maxWeeklyHours,
                            /** 알바생: 요일별 근무 가능 파트 id(기본 표) */
                            Map<Weekday, List<Long>> partsByDay,
                            /** 직원: 요일별 고정 출퇴근 [시작, 종료]. 비어 있으면 시간 자유 */
                            Map<Weekday, int[]> fixedByDay,
                            /** 휴무 요청 날짜. 이 날은 배치하지 않는다 */
                            Set<LocalDate> daysOff,
                            /** 알바생: 달별 가능 파트 표. 그 달에는 partsByDay 대신 쓴다 */
                            Map<YearMonth, Map<Weekday, List<Long>>> monthParts) {

        /** 달별 표가 없는 사람 */
        public StaffInfo(long id, String name, boolean fullTime, boolean minor, int hourlyWage, String title,
                         Integer contractWeeklyHours, Integer minWeeklyHours, Integer maxWeeklyHours,
                         Map<Weekday, List<Long>> partsByDay, Map<Weekday, int[]> fixedByDay, Set<LocalDate> daysOff) {
            this(id, name, fullTime, minor, hourlyWage, title, contractWeeklyHours, minWeeklyHours, maxWeeklyHours,
                    partsByDay, fixedByDay, daysOff, Map.of());
        }

        /** 그 날짜에 설 수 있는 파트 id. partsByDay 를 직접 읽지 말고 이것을 쓴다. */
        public List<Long> partsOn(LocalDate date) {
            return new PartTables(partsByDay, monthParts).on(date);
        }

        /** 그 달에 적용되는 표 */
        public Map<Weekday, List<Long>> partsIn(YearMonth month) {
            return new PartTables(partsByDay, monthParts).in(month);
        }
    }

    public record PartInfo(long id, String name, int startMin, int endMin, int breakMinutes) {}

    public record DayHours(int openMin, int closeMin) {}

    public record DemandInfo(Weekday day, int startMin, int endMin, int required) {}
}