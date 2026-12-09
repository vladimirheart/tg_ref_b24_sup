package com.example.panel.service;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SettingsDialogBadgePersistenceTest {
    private final SettingsDialogRuntimeConfigService service = new SettingsDialogRuntimeConfigService();
    @Test void savesBadgesWithoutDroppingOtherBadgeDomains() {
        Map<String,Object> config=new LinkedHashMap<>(Map.of("summary_badges",Map.of("default",Map.of("text","#123456"),"channel",Map.of("Telegram",Map.of("text","#abcdef")))));
        service.applySettings(Map.of("dialog_summary_badges",Map.of("status",Map.of("new",Map.of("background","#112233","text","#ffffff")))),config);
        var saved=(Map<?,?>)config.get("summary_badges");assertThat(saved.get("status")).isEqualTo(Map.of("new",Map.of("background","#112233","text","#ffffff")));assertThat(saved.containsKey("default")).isTrue();assertThat(saved.containsKey("channel")).isTrue();
    }
    @Test void rowPatchPreservesOtherRowsAndRejectsChangedSource() {
        var old=Map.of("background","#123456","text","#ffffff");
        Map<String,Object> config=new LinkedHashMap<>(Map.of("summary_badges",Map.of("status",Map.of("new",old,"closed",old))));
        var patch=Map.of("previous","new","expected",old,"value",Map.of("label","waiting","background","#abcdef","text","#111111"));
        service.applySettings(Map.of("dialog_summary_badge_row",patch),config);
        var saved=(Map<?,?>)((Map<?,?>)config.get("summary_badges")).get("status");assertThat(saved.containsKey("waiting")).isTrue();assertThat(saved.containsKey("closed")).isTrue();assertThat(saved.containsKey("new")).isFalse();
        var wrong=Map.of("previous","closed","expected",Map.of("text","#000000"),"value",Map.of("label","closed","background","#ffffff","text","#222222"));
        assertThatThrownBy(()->service.applySettings(Map.of("dialog_summary_badge_row",wrong),config)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void invalidColorCannotBePersisted() {
        assertThatThrownBy(()->service.applySettings(Map.of("dialog_summary_badges",Map.of("status",Map.of("x",Map.of("background","red;position:fixed","text","#ffffff")))),new LinkedHashMap<>())).isInstanceOf(IllegalArgumentException.class);
    }
}
