package com.company.componenthub.ai.application;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PreviewNodeRangeTest {
    @ParameterizedTest
    @CsvSource({
            "22.15.0, >=20 <23, true", "24.1.0, >=20 <23, false",
            "22.15.0, ^22.0.0, true", "24.1.0, ^22.0.0, false",
            "20.9.1, ~20.9.0, true", "20.10.0, ~20.9.0, false",
            "22.15.0, v22, true", "24.0.0, 22.x, false",
            "22.15.0, 20 || 22, true", "21.0.0, 20 || 22, false",
            "20.5.0, 18 - 20, true", "21.0.0, 18 - 20, false",
            "20.9.0, <=20, true", "20.9.0, >20, false",
            "21.0.0, >20, true", "20.0.0, <20, false",
            "0.2.4, ^0.2.3, true", "0.3.0, ^0.2.3, false",
            "0.0.4, ^0.0.3, false", "0.5.0, ^0, true",
            "22.0.0, >= 20, true", "22.0.0, *, true", "22.0.0, ^*, true"
    })
    void handlesStableEngineRanges(String version, String range, boolean expected) throws Exception {
        assertThat(PreviewNodeRange.matches(version, range)).isEqualTo(expected);
    }

    @Test void rejectsUninterpretableDeclarationsInsteadOfGuessing() {
        for (String range : java.util.List.of("lts/unknown", "$(download)", "22;exit", "20 ||", "22.0.0-beta")) {
            assertThatThrownBy(() -> PreviewNodeRange.matches("22.0.0", range)).isInstanceOf(java.io.IOException.class);
        }
    }
}
