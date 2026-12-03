package com.example.panel.service;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class LocationTreeVisibilityTest {
    final SettingsCatalogService catalog = new SettingsCatalogService();
    final Map<String, Object> tree = Map.of("Business", Map.of("Store", Map.of("City", List.of("Current", "Old"))));

    @ParameterizedTest
    @ValueSource(strings = {"business::Business", "type::Business::Store", "city::Business::Store::City"})
    void closedAncestorRemovesTheWholeBranch(String key) {
        assertThat(catalog.visibleLocationTree(tree, Map.of(key, " закрыт "))).isEmpty();
    }
    @Test void closedLocationIsExcludedButNamesInOtherPathsSurvive() {
        var input = Map.<String, Object>of("Business", Map.of("Store", Map.of("City", List.of("Current", "Old"))),
            "Other", Map.of("Store", Map.of("City", List.of("Old"))));
        assertThat(catalog.visibleLocationTree(input, Map.of("location::Business::Store::City::Old", "Закрыт")))
            .isEqualTo(Map.of("Business", Map.of("Store", Map.of("City", List.of("Current"))),
                "Other", Map.of("Store", Map.of("City", List.of("Old")))));
        assertThat(input).containsKey("Business");
    }
    @Test void missingStatusesPreserveLegacyAvailabilityAndNullTreeIsEmpty() {
        assertThat(catalog.visibleLocationTree(tree, Map.of())).isEqualTo(tree);
        assertThat(catalog.visibleLocationTree(null, null)).isEmpty();
    }
}
