package com.example.autoschedule.service;

import com.example.autoschedule.dto.StoreDto;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** PUT /api/stores/me 는 @Valid 로 이 검증을 거친다: 빈 매장 이름은 기본 이름으로 바꾸지 않고 400 으로 거절한다. */
class StoreNameValidationTest {

    final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    static StoreDto.Request named(String name) {
        return new StoreDto.Request(name, null, null, null, "08:00", "22:00", "08:00", "22:00", List.of(), null, 10_320);
    }

    @Test
    void aBlankStoreNameIsRejectedInKorean() {
        for (String blank : new String[]{null, "", "   "}) {
            assertThat(validator.validate(named(blank))).extracting(v -> v.getMessage())
                    .containsExactly("매장 이름을 입력해 주세요.");
        }
        assertThat(validator.validate(named("내 매장"))).isEmpty();
    }
}
