package com.example.autoschedule.service;

import com.example.autoschedule.dto.StaffDto;
import com.example.autoschedule.dto.StoreDto;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 달별 가능 파트 표의 저장·검증. 파트 10=오픈, 11=마감 은 내 매장, 99 는 남의 매장 파트. */
class StaffServiceMonthPartsTest {

    static final String NEXT = YearMonth.now().plusMonths(1).toString();
    static final String AFTER = YearMonth.now().plusMonths(2).toString();

    final StoreRepository stores = mock(StoreRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final WorkerAvailabilityRepository availability = mock(WorkerAvailabilityRepository.class);
    final StaffService service = new StaffService(new CurrentStore(stores), workers, availability, mock(StoreService.class),
            mock(ShiftRepository.class), mock(ScheduleRepository.class), mock(ReportService.class),
            mock(ScheduleChangeRepository.class), mock(CoverRequestRepository.class), mock(com.example.autoschedule.repository.AttendanceRepository.class));
    final Store store = new Store();
    final Worker worker = new Worker();

    StaffServiceMonthPartsTest() {
        store.setId(7L);
        store.setScale(Store.Scale.UNDER_5);
        store.getParts().addAll(List.of(part(10L), part(11L)));
        worker.setId(1L);
        worker.setName("이서준");
        worker.setStore(store);
        worker.setEmploymentType(Worker.EmploymentType.PART_TIME);
        worker.setHourlyWage(10_000);
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(workers.findByIdAndStoreId(1L, 7L)).thenReturn(Optional.of(worker));
    }

    static Part part(long id) {
        Part p = new Part();
        p.setId(id);
        p.setName("파트" + id);
        p.setStartTime(LocalTime.of(8, 0));
        p.setEndTime(LocalTime.of(12, 0));
        return p;
    }

    /** 월요일에만 ids */
    static List<List<String>> monday(String... ids) {
        List<List<String>> table = new ArrayList<>();
        table.add(List.of(ids));
        for (int i = 1; i < 7; i++) table.add(List.of());
        return table;
    }

    static StaffDto.Request request(Map<String, List<List<String>>> monthParts) {
        return new StaffDto.Request("이서준", Worker.EmploymentType.PART_TIME, "알바", 10_000, false, null, null,
                monday("10"), null, "", List.of(), monthParts, null);
    }

    private static HttpStatus status(Throwable t) {
        assertThat(t).isInstanceOf(ApiException.class);
        return ((ApiException) t).getStatus();
    }

    @Test
    void workerSubmitsATableForOneMonthAndTheDefaultStays() {
        service.submitAvailability(worker, null, monday("10"), List.of());
        StaffDto.Response got = service.submitAvailability(worker, NEXT, monday("11"), List.of());

        assertThat(got.availableParts()).isEqualTo(monday("10"));
        assertThat(got.monthParts()).containsOnlyKeys(NEXT);
        assertThat(got.monthParts().get(NEXT)).isEqualTo(monday("11"));

        // 다시 내면 그 달 표만 바뀐다
        got = service.submitAvailability(worker, NEXT, monday("10", "11"), List.of());
        assertThat(got.monthParts().get(NEXT)).isEqualTo(monday("10", "11"));
        assertThat(worker.getMonthAvailability()).hasSize(3); // 표식 1 + 칸 2
    }

    @Test
    void anEmptyMonthTableIsKeptAndRemovingItFallsBackToTheDefault() {
        StaffDto.Response got = service.submitAvailability(worker, NEXT, monday(), List.of());
        assertThat(got.monthParts().get(NEXT)).isEqualTo(monday());

        got = service.removeMonth(worker, NEXT);
        assertThat(got.monthParts()).isEmpty();
        assertThat(worker.getMonthAvailability()).isEmpty();
    }

    @Test
    void badMonthsArePartsOfAnotherStoreAndMissingTablesAreRejected() {
        for (String bad : List.of("2027-13", "2027-1", "2027/01", "next", "")) {
            assertThat(status(catchThrowable(() -> service.submitAvailability(worker, bad, monday("10"), List.of()))))
                    .as(bad).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        String tooFar = YearMonth.now().plusMonths(13).toString();
        String tooOld = YearMonth.now().minusMonths(2).toString();
        assertThat(status(catchThrowable(() -> service.submitAvailability(worker, tooFar, monday("10"), List.of()))))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> service.submitAvailability(worker, tooOld, monday("10"), List.of()))))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> service.submitAvailability(worker, NEXT, monday("99"), List.of()))))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> service.submitAvailability(worker, NEXT, null, List.of()))))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> service.removeMonth(worker, "2027-13")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(worker.getMonthAvailability()).isEmpty();
        // 범위의 양 끝은 받는다
        service.submitAvailability(worker, YearMonth.now().minusMonths(1).toString(), monday("10"), List.of());
        service.submitAvailability(worker, YearMonth.now().plusMonths(12).toString(), monday("10"), List.of());
    }

    @Test
    void ownerReplacesMonthTablesAndARequestWithoutThemLeavesThemAlone() {
        service.submitAvailability(worker, NEXT, monday("11"), List.of());

        // 옛 화면: monthParts 없이 저장해도 달별 표는 남는다
        assertThat(service.update(1L, 1L, request(null)).monthParts()).containsOnlyKeys(NEXT);

        // 보낸 목록으로 통째로 바꾼다: NEXT 는 빠져서 지워지고 AFTER 가 생긴다
        StaffDto.Response got = service.update(1L, 1L, request(Map.of(AFTER, monday("10"))));
        assertThat(got.monthParts()).containsOnlyKeys(AFTER);
        assertThat(got.monthParts().get(AFTER)).isEqualTo(monday("10"));

        assertThat(service.update(1L, 1L, request(Map.of())).monthParts()).isEmpty();
    }

    @Test
    void ownerInputIsValidatedButAnAlreadyStoredOldMonthPasses() {
        assertThat(status(catchThrowable(() -> service.update(1L, 1L, request(Map.of("2027-13", monday("10")))))))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> service.update(1L, 1L, request(Map.of("2020-01", monday("10")))))))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> service.update(1L, 1L, request(Map.of(NEXT, monday("99")))))))
                .isEqualTo(HttpStatus.BAD_REQUEST);

        // 예전에 저장된 달은 화면이 그대로 돌려보내므로 막지 않는다
        worker.getMonthAvailability().add(new WorkerMonthAvailability(worker, "2020-01", null, null));
        assertThat(service.update(1L, 1L, request(Map.of("2020-01", monday("10")))).monthParts()).containsOnlyKeys("2020-01");
    }

    @Test
    void ownerCannotTouchAnotherStoresWorkerAndFullTimeStaffHaveNoMonthTables() {
        when(workers.findByIdAndStoreId(2L, 7L)).thenReturn(Optional.empty()); // 남의 매장 구성원
        assertThat(status(catchThrowable(() -> service.update(1L, 2L, request(Map.of(NEXT, monday("10")))))))
                .isEqualTo(HttpStatus.NOT_FOUND);

        service.submitAvailability(worker, NEXT, monday("11"), List.of());
        StaffDto.Request fullTime = new StaffDto.Request("이서준", Worker.EmploymentType.FULL_TIME, "정직원", 10_000, false,
                40, null, null, null, "", List.of(), Map.of(NEXT, monday("10")), null);
        assertThat(service.update(1L, 1L, fullTime).monthParts()).isEmpty();
    }

    @Test
    void deletingAPartRemovesItFromMonthTablesToo() {
        StoreService storeService = new StoreService(stores, new CurrentStore(stores), mock(UserRepository.class), availability, workers,
                mock(ShiftRepository.class));
        when(stores.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        storeService.save(1L, new StoreDto.Request("매장", null, null, null, "08:00", "22:00", "08:00", "22:00",
                List.of(new StoreDto.PartItem("10", "오픈", null, "08:00", "12:00", 0, 1)), null, 10_320));

        verify(availability).deleteByPartIdIn(List.of(11L));
        verify(availability).deleteMonthRowsByPartIdIn(List.of(11L));
    }
}
