package com.example.autoschedule.service;

import com.example.autoschedule.entity.*;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class StaffServiceDeleteRecomputeTest {

    @Test
    void deletingAWorkerRecomputesTheStoredTotalsOfTheirSchedules() {
        StoreRepository stores = mock(StoreRepository.class);
        WorkerRepository workers = mock(WorkerRepository.class);
        ScheduleRepository schedules = mock(ScheduleRepository.class);
        Store store = new Store();
        store.setId(7L);
        store.setScale(Store.Scale.UNDER_5);
        Worker gone = new Worker();
        gone.setId(1L);
        gone.setName("퇴사");
        gone.setEmploymentType(Worker.EmploymentType.PART_TIME);
        gone.setHourlyWage(10_000);
        Worker stays = new Worker();
        stays.setId(2L);
        stays.setName("남음");
        stays.setEmploymentType(Worker.EmploymentType.PART_TIME);
        stays.setHourlyWage(10_000);

        Schedule nov = new Schedule();
        nov.setId(3L);
        nov.setStore(store);
        nov.setTargetYearMonth("2026-11");
        nov.addShift(shift("a", gone, "2026-11-02"));
        nov.addShift(shift("b", stays, "2026-11-03"));
        nov.setExpectedLaborCost(80_000);
        nov.setTotalWorkHours(8);

        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(workers.findByIdAndStoreId(1L, 7L)).thenReturn(Optional.of(gone));
        when(workers.findByStoreIdOrderById(7L)).thenReturn(List.of(stays));
        when(schedules.findByStoreIdOrderByTargetYearMonthDesc(7L)).thenReturn(List.of(nov));
        when(schedules.findByStoreIdAndTargetYearMonth(eq(7L), anyString())).thenReturn(List.of());

        ReportService report = new ReportService(new CurrentStore(stores), schedules, workers);
        StaffService staff = new StaffService(new CurrentStore(stores), workers, mock(WorkerAvailabilityRepository.class),
                mock(StoreService.class), mock(ShiftRepository.class), schedules, report,
                mock(ScheduleChangeRepository.class), mock(CoverRequestRepository.class), mock(com.example.autoschedule.repository.AttendanceRepository.class));

        staff.delete(1L, 1L);

        assertThat(nov.getShifts()).extracting(Shift::getId).containsExactly("b");
        assertThat(nov.getExpectedLaborCost()).isEqualTo(40_000);
        assertThat(nov.getTotalWorkHours()).isEqualTo(4);
    }

    static Shift shift(String id, Worker w, String date) {
        Shift s = new Shift();
        s.setId(id);
        s.setWorker(w);
        s.setWorkDate(LocalDate.parse(date));
        s.setStartTime(LocalTime.of(9, 0));
        s.setEndTime(LocalTime.of(13, 0));
        s.setBreakMinutes(0);
        s.setStatus(Shift.Status.NORMAL);
        return s;
    }
}
