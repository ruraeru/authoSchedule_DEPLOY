package com.example.autoschedule.service;

import com.example.autoschedule.dto.StoreDto;
import com.example.autoschedule.entity.Part;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.StoreDemand;
import com.example.autoschedule.entity.StoreHours;
import com.example.autoschedule.entity.Weekday;
import com.example.autoschedule.repository.ShiftRepository;
import com.example.autoschedule.repository.StoreRepository;
import com.example.autoschedule.repository.UserRepository;
import com.example.autoschedule.repository.WorkerAvailabilityRepository;
import com.example.autoschedule.repository.WorkerRepository;
import com.example.autoschedule.util.TimeCodec;
import com.example.autoschedule.exception.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 로그인한 사용자의 매장 가운데 이 요청의 매장(CurrentStore) 하나를 프론트의 Store 묶음으로 읽고 쓴다. 목록·추가도 여기 있다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StoreService {

    private static final int DAYS = Weekday.values().length;
    private static final int DEFAULT_BREAK_MINUTES = 30;
    /** 상시 근로자 수가 이 이상이면 5인 이상 사업장 */
    private static final int OVER_5_STAFF = 5;
    static final int MAX_STORES = 5;
    private static final String DEFAULT_NAME = "내 매장";
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private final StoreRepository storeRepository;
    private final CurrentStore currentStore;
    private final UserRepository userRepository;
    private final WorkerAvailabilityRepository availabilityRepository;
    private final WorkerRepository workerRepository;
    private final ShiftRepository shiftRepository;

    /** 매장이 없는 사용자는 프론트 기본값으로 매장을 만들어 돌려준다. */
    @Transactional
    public StoreDto.Response get(Long userId) {
        Store store = ensureStore(userId);
        if (store.getShareCode() == null) {
            store.setShareCode(newShareCode());
        }
        return toResponse(store);
    }

    /** 링크를 새로 만든다. 예전 링크와 그 링크로 받은 알바생 로그인은 더 이상 쓸 수 없다. */
    @Transactional
    public StoreDto.Response rotateShareCode(Long userId) {
        Store store = ensureStore(userId);
        store.setShareCode(newShareCode());
        return toResponse(store);
    }

    /** 헷갈리는 글자(0/o, 1/l/i)를 뺀 31자 × 10자리 = 약 49비트. 추측으로 맞힐 수 없다. */
    private static String newShareCode() {
        String alphabet = "abcdefghjkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    @Transactional
    public Store ensureStore(Long userId) {
        return currentStore.find(userId).orElseGet(() -> createFirst(userId, defaultRequest(DEFAULT_NAME)));
    }

    /**
     * 첫 매장 만들기. 동시에 첫 요청 둘이 오면 사용자 행 잠금이 줄을 세우고, 뒤에 온 쪽은 앞 요청이 만든 매장을
     * 잠금 읽기(스냅샷이 아니라 최신 커밋을 본다)로 발견해 409 로 끝난다. 화면은 다시 요청한다.
     * 진 쪽이 그 매장을 그대로 돌려주지 않는 이유: 이 트랜잭션의 옛 스냅샷(REPEATABLE READ)이 파트·영업시간을 빈 값으로 읽는다.
     */
    private Store createFirst(Long userId, StoreDto.Request request) {
        userRepository.findWithLockById(userId);
        if (storeRepository.findFirstWithLockByUserIdOrderByIdAsc(userId).isPresent()) {
            throw ApiException.conflict("매장을 준비하고 있습니다. 잠시 후 다시 시도해 주세요.");
        }
        return create(userId, request);
    }

    /** 내 매장 목록(만든 순서). 헤더와 무관하다. 매장이 없는 사용자에게는 기본 매장을 만들어 돌려준다. */
    @Transactional
    public List<StoreDto.Summary> list(Long userId) {
        List<Store> stores = storeRepository.findByUserIdOrderByIdAsc(userId);
        if (stores.isEmpty()) stores = List.of(createFirst(userId, defaultRequest(DEFAULT_NAME)));
        return stores.stream().map(StoreService::summary).toList();
    }

    /** 매장을 하나 더 만든다(새 계정의 기본 매장과 같은 설정). 사용자 행 잠금이 먼저라 동시 추가가 상한을 넘지 못한다. */
    @Transactional
    public StoreDto.Summary add(Long userId, String name) {
        userRepository.findWithLockById(userId);
        if (storeRepository.countByUserId(userId) >= MAX_STORES) {
            throw ApiException.conflict("매장은 계정당 최대 " + MAX_STORES + "개까지 만들 수 있습니다.");
        }
        return summary(create(userId, defaultRequest(name)));
    }

    private static StoreDto.Summary summary(Store store) {
        return new StoreDto.Summary(store.getId(), store.getName(), store.getBranch() == null ? "" : store.getBranch());
    }

    /** 매장이 없으면 만들고 있으면 수정한다. 파트·필요 인원·영업시간은 요청 내용으로 맞춘다. */
    @Transactional
    public StoreDto.Response save(Long userId, StoreDto.Request request) {
        Store store = currentStore.find(userId).orElse(null);
        return toResponse(store == null ? createFirst(userId, request) : update(store, request));
    }

    // ---- 쓰기 ----

    private Store create(Long userId, StoreDto.Request request) {
        Store store = new Store();
        store.setUser(userRepository.getReferenceById(userId));
        return update(store, request);
    }

    private Store update(Store store, StoreDto.Request r) {
        store.setName(r.name().trim());
        store.setBranch(r.branch() == null || r.branch().isBlank() ? null : r.branch().trim());
        store.setSizeMode(r.sizeMode() != null ? r.sizeMode()
                : r.size() == null ? Store.SizeMode.AUTO : Store.SizeMode.valueOf(r.size().name()));
        store.setScale(scaleOf(store));
        store.setMinimumWage(r.minimumWage());

        replaceHours(store, r);
        reconcileParts(store, r.parts());
        replaceDemand(store, r.demand() != null ? r.demand() : demandFromParts(r.parts()));

        return storeRepository.saveAndFlush(store);
    }

    /** 구성원 수가 바뀐 뒤 부른다. AUTO 면 규모를 다시 정한다. */
    @Transactional
    public void refreshScale(Store store) {
        store.setScale(scaleOf(store));
    }

    // shortcut: 상시 근로자 수를 등록 구성원 수로 본다(프론트 sizeOf 와 같음). 법 기준은 직전 1개월 평균 인원이다.
    private Store.Scale scaleOf(Store store) {
        Store.SizeMode mode = store.getSizeMode() == null ? Store.SizeMode.AUTO : store.getSizeMode();
        if (mode != Store.SizeMode.AUTO) return Store.Scale.valueOf(mode.name());
        long staff = store.getId() == null ? 0 : workerRepository.countByStoreIdAndRetiredAtIsNull(store.getId());
        return staff >= OVER_5_STAFF ? Store.Scale.OVER_5 : Store.Scale.UNDER_5;
    }

    /** 프론트는 파트별 필요 인원만 보낸다. 파트 시간대마다 매일 그 인원이 필요하다고 본다(겹치는 파트는 더해진다). */
    private static List<StoreDto.DemandItem> demandFromParts(List<StoreDto.PartItem> parts) {
        return parts.stream()
                .map(p -> new StoreDto.DemandItem(p.start(), p.end(), p.required() == null ? 1 : p.required(), null))
                .toList();
    }

    /** 평일(월~금)과 주말(토·일) 영업시간을 요일별 행으로 풀어 저장한다. 공휴일은 프론트가 처리한다. */
    private void replaceHours(Store store, StoreDto.Request r) {
        LocalTime open = TimeCodec.start(r.open());
        LocalTime close = TimeCodec.end(open, r.close());
        LocalTime weekendOpen = TimeCodec.start(r.weekendOpen());
        LocalTime weekendClose = TimeCodec.end(weekendOpen, r.weekendClose());

        store.getHours().clear();
        for (Weekday day : Weekday.values()) {
            boolean weekend = day == Weekday.SAT || day == Weekday.SUN;
            StoreHours hours = new StoreHours();
            hours.setStore(store);
            hours.setDayOfWeek(day);
            hours.setOpenTime(weekend ? weekendOpen : open);
            hours.setCloseTime(weekend ? weekendClose : close);
            store.getHours().add(hours);
        }
    }

    /**
     * 요청의 파트를 기준으로 맞춘다: 내 매장에 있는 숫자 id 는 수정, 그 외(새 id·임시 id)는 추가, 요청에 없는 기존 파트는 삭제.
     * DB 의 FK 는 Hibernate 가 만든 것이라 ON DELETE 동작이 없다. 그래서 지우는 파트를 가리키던 근무는 파트 없는 근무로 바꾸고,
     * 구성원의 가능 파트 행은 지운 뒤에 파트를 지운다(프론트 mock 의 updateStore 와 같은 동작).
     */
    private void reconcileParts(Store store, List<StoreDto.PartItem> items) {
        Map<Long, Part> existing = store.getParts().stream().collect(Collectors.toMap(Part::getId, Function.identity()));
        Set<Part> keep = new HashSet<>();
        for (StoreDto.PartItem item : items) {
            Part part = existing.get(parseId(item.id()));
            if (part == null) {
                part = new Part();
                part.setStore(store);
                store.getParts().add(part);
            }
            LocalTime start = TimeCodec.start(item.start());
            part.setName(item.name().trim());
            part.setStartTime(start);
            part.setEndTime(TimeCodec.end(start, item.end()));
            part.setBreakMinutes(item.breakMinutes() == null ? DEFAULT_BREAK_MINUTES : item.breakMinutes());
            part.setRequiredCount(item.required() == null ? 1 : item.required());
            keep.add(part);
        }
        List<Long> removed = existing.values().stream().filter(p -> !keep.contains(p)).map(Part::getId).toList();
        if (!removed.isEmpty()) {
            shiftRepository.clearPart(removed);
            availabilityRepository.deleteByPartIdIn(removed);
            availabilityRepository.deleteMonthRowsByPartIdIn(removed);
        }
        store.getParts().removeIf(p -> !keep.contains(p));
    }

    /** days 가 없으면 매일, 있으면 그 요일마다 한 행씩 저장한다. */
    private void replaceDemand(Store store, List<StoreDto.DemandItem> items) {
        store.getDemand().clear();
        for (StoreDto.DemandItem item : items) {
            LocalTime start = TimeCodec.start(item.start());
            LocalTime end = TimeCodec.end(start, item.end());
            List<Integer> days = item.days() == null || item.days().isEmpty()
                    ? java.util.stream.IntStream.range(0, DAYS).boxed().toList()
                    : item.days().stream().distinct().sorted().toList();
            for (int day : days) {
                StoreDemand demand = new StoreDemand();
                demand.setStore(store);
                demand.setDayOfWeek(Weekday.values()[day]);
                demand.setStartTime(start);
                demand.setEndTime(end);
                demand.setRequiredCount(item.required());
                store.getDemand().add(demand);
            }
        }
    }

    /** 프론트 기본값(defaults.ts)과 같은 매장. */
    private static StoreDto.Request defaultRequest(String name) {
        return new StoreDto.Request(name, null, Store.SizeMode.AUTO, null, "08:00", "22:00", "08:00", "22:00",
                List.of(new StoreDto.PartItem(null, "오픈", null, "08:00", "12:00", DEFAULT_BREAK_MINUTES, 1),
                        new StoreDto.PartItem(null, "미들", null, "12:00", "17:00", DEFAULT_BREAK_MINUTES, 1),
                        new StoreDto.PartItem(null, "마감", null, "17:00", "22:00", DEFAULT_BREAK_MINUTES, 1)),
                null,
                LaborRules.on(java.time.LocalDate.now()).minimumWage());
    }

    // ---- 읽기 ----

    private StoreDto.Response toResponse(Store store) {
        Map<Weekday, StoreHours> hours = store.getHours().stream()
                .collect(Collectors.toMap(StoreHours::getDayOfWeek, Function.identity()));
        StoreHours weekday = hours.getOrDefault(Weekday.MON, hours.values().stream().findFirst().orElse(null));
        StoreHours weekend = hours.getOrDefault(Weekday.SAT, hours.getOrDefault(Weekday.SUN, weekday));

        return new StoreDto.Response(store.getId(), store.getName(), store.getBranch() == null ? "" : store.getBranch(),
                store.getSizeMode() == null ? Store.SizeMode.AUTO : store.getSizeMode(), store.getScale(),
                open(weekday), close(weekday), open(weekend), close(weekend),
                partItems(store), demandItems(store), store.getMinimumWage(), store.getShareCode());
    }

    /** 파트를 시작 시각 순서로. 알바생 링크 화면도 이 목록을 쓴다. */
    public List<StoreDto.PartItem> partItems(Store store) {
        List<Part> parts = store.getParts().stream().sorted(Comparator.comparing(Part::getStartTime)).toList();
        List<StoreDto.PartItem> partItems = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            partItems.add(new StoreDto.PartItem(String.valueOf(p.getId()), p.getName(), tone(i, parts.size()),
                    TimeCodec.formatStart(p.getStartTime()), TimeCodec.formatEnd(p.getStartTime(), p.getEndTime()),
                    p.getBreakMinutes(), p.getRequiredCount() == null ? 1 : p.getRequiredCount()));
        }
        return partItems;
    }

    /** 같은 (시작, 종료, 인원)인 요일 행들을 days 로 묶는다. 7일 전부면 days 를 생략(매일)한다. */
    private List<StoreDto.DemandItem> demandItems(Store store) {
        List<StoreDemand> rows = store.getDemand().stream()
                .sorted(Comparator.comparing(StoreDemand::getStartTime)
                        .thenComparing(StoreDemand::getEndTime)
                        .thenComparing(StoreDemand::getRequiredCount)
                        .thenComparing(StoreDemand::getDayOfWeek))
                .toList();
        Map<String, List<StoreDemand>> grouped = new LinkedHashMap<>();
        for (StoreDemand row : rows) {
            grouped.computeIfAbsent(row.getStartTime() + "|" + row.getEndTime() + "|" + row.getRequiredCount(),
                    k -> new ArrayList<>()).add(row);
        }
        return grouped.values().stream().map(group -> {
            StoreDemand first = group.get(0);
            List<Integer> days = group.stream().map(g -> g.getDayOfWeek().ordinal()).toList();
            return new StoreDto.DemandItem(TimeCodec.formatStart(first.getStartTime()),
                    TimeCodec.formatEnd(first.getStartTime(), first.getEndTime()),
                    first.getRequiredCount(), days.size() == DAYS ? null : days);
        }).toList();
    }

    // ---- 내부 ----

    /** shortcut: parts 에 tone 컬럼이 없어 시작 시각 순서로 오픈/미들/마감을 정한다. */
    private static String tone(int index, int size) {
        if (index == 0) {
            return "open";
        }
        return index == size - 1 ? "close" : "middle";
    }

    private static String open(StoreHours h) {
        return h == null ? "09:00" : TimeCodec.formatStart(h.getOpenTime());
    }

    private static String close(StoreHours h) {
        return h == null ? "22:00" : TimeCodec.formatEnd(h.getOpenTime(), h.getCloseTime());
    }

    /** 숫자가 아니면(새 파트의 임시 id 포함) null → 새 파트로 취급한다. */
    private static Long parseId(String id) {
        try {
            return id == null ? null : Long.valueOf(id);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
