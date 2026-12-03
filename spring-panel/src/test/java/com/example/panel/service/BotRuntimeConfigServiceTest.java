package com.example.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.panel.entity.Channel;
import com.example.panel.config.MultibusinessFeatureFlags;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class BotRuntimeConfigServiceTest {

    @Test
    void activeGeneralBindingUsesOnlyVerifiedScopedTemplate() {
        BotRuntimeChannelService channels = mock(BotRuntimeChannelService.class);
        GeneralChannelQuestionTemplateService general = mock(GeneralChannelQuestionTemplateService.class);
        MultibusinessFeatureFlags flags = mock(MultibusinessFeatureFlags.class);
        Channel channel = new Channel();
        channel.setId(44L);
        when(channels.findChannel(44L)).thenReturn(Optional.of(channel));
        when(general.findBinding(44L)).thenReturn(Optional.of(
            new GeneralChannelQuestionTemplateService.Binding(44L, "q-general", "hash", true)));
        when(flags.isFoundationEnabled()).thenReturn(true);
        when(flags.isGeneralChannelResolution()).thenReturn(true);
        when(general.resolve(44L)).thenReturn(Optional.of(new GeneralChannelQuestionTemplateService.RuntimeConfig(
            44L, "GENERAL", "GENERAL_CHANNEL", "q-general", "hash",
            Map.of("question_templates", java.util.List.of(Map.of("id", "q-general"))), Map.of(), Map.of())));

        BotRuntimeConfigService service = new BotRuntimeConfigService(channels, mock(SharedConfigService.class),
            new BotSettingsPayloadNormalizer(), new ObjectMapper(), general, flags, mock(BusinessQuestionTemplateRegistryService.class),
            mock(UnifiedChannelQuestionnaireService.class), new SettingsCatalogService());
        BotRuntimeConfigService.RuntimeConfigLookup config = service.findRuntimeConfig(44L).orElseThrow();

        assertThat(config.scopeKind()).isEqualTo("GENERAL");
        assertThat(config.scopeSelectionSource()).isEqualTo("GENERAL_CHANNEL");
        assertThat(config.questionTemplateId()).isEqualTo("q-general");
        assertThat(config.templateSha256()).isEqualTo("hash");
        assertThat(config.locationTree()).isEmpty();
        assertThat(config.presetDefinitions()).isEmpty();
    }

    @Test
    void staleGeneralBindingCannotFallBackToLegacyTemplate() {
        BotRuntimeChannelService channels = mock(BotRuntimeChannelService.class);
        GeneralChannelQuestionTemplateService general = mock(GeneralChannelQuestionTemplateService.class);
        MultibusinessFeatureFlags flags = mock(MultibusinessFeatureFlags.class);
        Channel channel = new Channel();
        channel.setId(44L);
        when(channels.findChannel(44L)).thenReturn(Optional.of(channel));
        when(general.findBinding(44L)).thenReturn(Optional.of(
            new GeneralChannelQuestionTemplateService.Binding(44L, "q-general", "old-hash", true)));
        when(flags.isFoundationEnabled()).thenReturn(true);
        when(flags.isGeneralChannelResolution()).thenReturn(true);
        when(general.resolve(44L)).thenReturn(Optional.empty());

        BotRuntimeConfigService service = new BotRuntimeConfigService(channels, mock(SharedConfigService.class),
            new BotSettingsPayloadNormalizer(), new ObjectMapper(), general, flags, mock(BusinessQuestionTemplateRegistryService.class),
            mock(UnifiedChannelQuestionnaireService.class), new SettingsCatalogService());

        assertThatThrownBy(() -> service.findRuntimeConfig(44L))
            .isInstanceOf(BotRuntimeConfigService.ScopedRuntimeConfigUnavailableException.class);
    }

    @Test
    void findRuntimeConfigBuildsChannelScopedSnapshot() {
        BotRuntimeChannelService channelService = mock(BotRuntimeChannelService.class);
        SharedConfigService sharedConfigService = mock(SharedConfigService.class);
        BotSettingsPayloadNormalizer normalizer = new BotSettingsPayloadNormalizer();
        ObjectMapper objectMapper = new ObjectMapper();

        Channel channel = new Channel();
        channel.setId(44L);
        channel.setQuestionTemplateId("q-channel");
        channel.setRatingTemplateId("rate-channel");
        when(channelService.findChannel(44L)).thenReturn(Optional.of(channel));
        when(sharedConfigService.loadSettings()).thenReturn(Map.of(
            "bot_settings", Map.of(
                "question_templates", java.util.List.of(
                    Map.of("id", "q-default", "question_flow", java.util.List.of()),
                    Map.of("id", "q-channel", "question_flow", java.util.List.of())
                ),
                "active_template_id", "q-default",
                "rating_templates", java.util.List.of(
                    Map.of("id", "rate-default", "scale_size", 5),
                    Map.of("id", "rate-channel", "scale_size", 3)
                ),
                "active_rating_template_id", "rate-default"
            )
        ));
        when(sharedConfigService.loadLocations()).thenReturn(objectMapper.valueToTree(Map.of(
            "tree", Map.of("Retail", Map.of("store", Map.of("Moscow", java.util.List.of("Tverskaya"))))
        )));
        when(sharedConfigService.presetDefinitions()).thenReturn(Map.of(
            "locations", Map.of("label", "Структура локаций")
        ));

        BotRuntimeConfigService service = new BotRuntimeConfigService(
            channelService,
            sharedConfigService,
            normalizer,
            objectMapper,
            mock(GeneralChannelQuestionTemplateService.class),
            mock(MultibusinessFeatureFlags.class),
            mock(BusinessQuestionTemplateRegistryService.class),
            mock(UnifiedChannelQuestionnaireService.class), new SettingsCatalogService()
        );

        BotRuntimeConfigService.RuntimeConfigLookup lookup = service.findRuntimeConfig(44L).orElseThrow();

        assertThat(lookup.channelId()).isEqualTo(44L);
        assertThat(lookup.botSettings()).containsEntry("active_template_id", "q-channel");
        assertThat(lookup.botSettings()).containsEntry("active_rating_template_id", "rate-channel");
        assertThat(lookup.locationTree()).containsKey("Retail");
        assertThat(lookup.presetDefinitions()).containsKey("locations");
    }

    @Test
    void unifiedQuestionnaireUsesCanonicalBusinessNamesForLocationTree() {
        BotRuntimeChannelService channels = mock(BotRuntimeChannelService.class);
        SharedConfigService config = mock(SharedConfigService.class);
        UnifiedChannelQuestionnaireService unified = mock(UnifiedChannelQuestionnaireService.class);
        Channel channel = new Channel();
        channel.setId(44L);
        when(channels.findChannel(44L)).thenReturn(Optional.of(channel));
        when(unified.resolve(44L)).thenReturn(Optional.of(new UnifiedChannelQuestionnaireService.RuntimeConfig(
            44L, "q-unified", "a".repeat(64), Map.of("active_template_id", "q-unified"), Map.of(),
            java.util.List.of(new UnifiedChannelQuestionnaireService.BusinessOption(7L, "Блинбери")))));
        ObjectMapper mapper = new ObjectMapper();
        when(config.loadLocations()).thenReturn(mapper.valueToTree(Map.of("tree", Map.of(
            "БлинБери", Map.of("Корпоративная сеть", Map.of("Москва", java.util.List.of("Тверская"))),
            "Другой бизнес", Map.of("Сеть", Map.of("Казань", java.util.List.of("Кремлёвская")))
        ))));
        when(config.presetDefinitions()).thenReturn(Map.of());

        BotRuntimeConfigService service = new BotRuntimeConfigService(
            channels, config, new BotSettingsPayloadNormalizer(), mapper,
            mock(GeneralChannelQuestionTemplateService.class), mock(MultibusinessFeatureFlags.class),
            mock(BusinessQuestionTemplateRegistryService.class), unified, new SettingsCatalogService());

        BotRuntimeConfigService.RuntimeConfigLookup lookup = service.findRuntimeConfig(44L).orElseThrow();

        assertThat(lookup.locationTree())
            .containsOnlyKeys("Блинбери")
            .containsEntry("Блинбери", Map.of("Корпоративная сеть", Map.of("Москва", java.util.List.of("Тверская"))));
    }

    @Test void businessBoundChannelNeverFallsBackToLegacySettingsEvenWithFlagsOff() {
        BotRuntimeChannelService channels=mock(BotRuntimeChannelService.class);
        var businesses=mock(BusinessQuestionTemplateRegistryService.class);
        var config=mock(SharedConfigService.class);
        Channel channel=new Channel();channel.setId(44L);
        when(channels.findChannel(44L)).thenReturn(Optional.of(channel));
        when(businesses.hasActiveChannelBindings(44L)).thenReturn(true);
        var service=new BotRuntimeConfigService(channels,config,new BotSettingsPayloadNormalizer(),new ObjectMapper(),
            mock(GeneralChannelQuestionTemplateService.class),new MultibusinessFeatureFlags(),businesses,
            mock(UnifiedChannelQuestionnaireService.class), new SettingsCatalogService());
        assertThatThrownBy(()->service.findRuntimeConfig(44L)).isInstanceOf(BotRuntimeConfigService.ScopedRuntimeConfigUnavailableException.class);
        org.mockito.Mockito.verifyNoInteractions(config);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void runtimeExcludesClosedLocationsBeforeCanonicalBusinessRename(boolean unifiedChannel) {
        var channels = mock(BotRuntimeChannelService.class);
        var shared = mock(SharedConfigService.class);
        var unified = mock(UnifiedChannelQuestionnaireService.class);
        var mapper = new ObjectMapper();
        Channel channel = new Channel(); channel.setId(44L);
        when(channels.findChannel(44L)).thenReturn(Optional.of(channel));
        var names = java.util.List.of("Дом Быта", "Дом быта", "Штеменко, 2", "Штеменко 2", "ТЦ Юбилейный", "Юбилейный ТЦ", "Площадь Ленина", "Площадь Ленина_п");
        var locations = mapper.valueToTree(Map.of("tree", Map.of("БлинБери", Map.of("Сеть", Map.of("Волгоград", names))),
            "statuses", Map.of("location::БлинБери::Сеть::Волгоград::Дом быта", "Закрыт",
                "location::БлинБери::Сеть::Волгоград::Штеменко 2", "Закрыт",
                "location::БлинБери::Сеть::Волгоград::Юбилейный ТЦ", "Закрыт")));
        when(shared.loadLocations()).thenReturn(locations);
        when(shared.loadSettings()).thenReturn(Map.of());
        when(shared.presetDefinitions()).thenReturn(Map.of());
        if (unifiedChannel) when(unified.resolve(44L)).thenReturn(Optional.of(new UnifiedChannelQuestionnaireService.RuntimeConfig(
            44L, "q-unified", "a".repeat(64), Map.of(), Map.of(),
            java.util.List.of(new UnifiedChannelQuestionnaireService.BusinessOption(7L, "Блинбери")))));
        var service = new BotRuntimeConfigService(channels, shared, new BotSettingsPayloadNormalizer(), mapper,
            mock(GeneralChannelQuestionTemplateService.class), new MultibusinessFeatureFlags(),
            mock(BusinessQuestionTemplateRegistryService.class), unified, new SettingsCatalogService());
        var tree = service.findRuntimeConfig(44L).orElseThrow().locationTree();
        assertThat(tree).isEqualTo(Map.of(unifiedChannel ? "Блинбери" : "БлинБери", Map.of("Сеть", Map.of("Волгоград",
            java.util.List.of("Дом Быта", "Площадь Ленина", "Площадь Ленина_п", "ТЦ Юбилейный", "Штеменко, 2")))));
        assertThat(locations.at("/tree/БлинБери/Сеть/Волгоград").size()).isEqualTo(8);
        org.mockito.Mockito.verify(shared, org.mockito.Mockito.never()).saveLocations(org.mockito.ArgumentMatchers.any());
    }
}
