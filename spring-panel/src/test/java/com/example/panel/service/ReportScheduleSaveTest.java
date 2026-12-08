package com.example.panel.service;
import com.example.panel.entity.Channel;
import com.example.panel.repository.ChannelRepository;
import com.example.panel.security.PanelUserPrincipal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ReportScheduleSaveTest {
    SharedConfigService shared;ChannelRepository channels;SettingsUpdateService service;
    Authentication actor;Map<String,Object> raw;
    @BeforeEach void setup() {
        shared=mock(SharedConfigService.class);channels=mock(ChannelRepository.class);
        var top=mock(SettingsTopLevelUpdateService.class);
        when(top.applyTopLevelUpdates(anyMap(),anyMap())).thenAnswer(inv->{
            Map<String,Object> target=inv.getArgument(1);Map<String,Object> payload=inv.getArgument(0);
            target.put("reporting_config",payload.get("reporting_config"));return true;
        });
        when(shared.loadSettings()).thenReturn(Map.of("unrelated","preserved"));
        service=new SettingsUpdateService(shared,mock(SettingsDialogConfigUpdateService.class),top,
                mock(SettingsLocationsUpdateService.class),mock(QuestionTemplateSettingsService.class),channels);
        var principal=new PanelUserPrincipal(700,"owner","test",true,AuthorityUtils.createAuthorityList("PAGE_SETTINGS","PAGE_DIALOGS","EDIT_SETTINGS_REPORTING"));
        actor=new UsernamePasswordAuthenticationToken(principal,"",principal.getAuthorities());
        raw=new LinkedHashMap<>(Map.of("format",ReportScheduleConfig.FORMAT,"enabled",true,"period_days",7,"frequency","daily","send_at","09:00","channel_id",21,"recipient_user","-100123","owner_id",999));
    }
    Channel channel(String platform,boolean active) {var result=new Channel();result.setId(21L);result.setPlatform(platform);result.setActive(active);return result;}
    @Test void activeTelegramConfigSavesOwnedSnapshotAndKeepsOtherSettings() {
        when(channels.findById(21L)).thenReturn(Optional.of(channel("telegram",true)));
        var result=service.updateSettings(Map.of("reporting_config",raw),actor);
        assertThat(result.get("success")).isEqualTo(true);
        var config=(Map<?,?>)result.get("reporting_config");assertThat(config.get("owner_id")).isEqualTo(700L);
        assertThat(config.get("owner_username")).isEqualTo("owner");assertThat(config.get("revision")).isNotNull();
        assertThat(raw.get("owner_id")).isEqualTo(999);
        verify(shared).saveSettings(argThat(saved->saved.get("unrelated").equals("preserved")&&saved.get("reporting_config").equals(config)));
    }
    @Test void inactiveOrUnsupportedSenderCannotActivateAndDoesNotSave() {
        when(channels.findById(21L)).thenReturn(Optional.of(channel("max",true)));
        assertThat(service.updateSettings(Map.of("reporting_config",raw),actor).get("success")).isEqualTo(false);
        when(channels.findById(21L)).thenReturn(Optional.of(channel("telegram",false)));
        assertThat(service.updateSettings(Map.of("reporting_config",raw),actor).get("success")).isEqualTo(false);
        verify(shared,never()).saveSettings(any());
    }
    @Test void missingDialogPermissionOrBadRecipientCannotActivate() {
        var principal=new PanelUserPrincipal(700,"owner","test",true,AuthorityUtils.createAuthorityList("PAGE_SETTINGS","EDIT_SETTINGS_REPORTING"));
        var denied=new UsernamePasswordAuthenticationToken(principal,"",principal.getAuthorities());
        assertThat(service.updateSettings(Map.of("reporting_config",raw),denied).get("success")).isEqualTo(false);
        raw.put("recipient_user","@unsupported_username");
        assertThat(service.updateSettings(Map.of("reporting_config",raw),actor).get("success")).isEqualTo(false);
        verify(shared,never()).saveSettings(any());verifyNoInteractions(channels);
    }
    @Test void storageFailureIsNotReportedAsSuccessfulSave() {
        raw.put("enabled",false);doThrow(new IllegalStateException("Не удалось записать конфигурацию")).when(shared).saveSettings(any());
        var result=service.updateSettings(Map.of("reporting_config",raw),actor);
        assertThat(result.get("success")).isEqualTo(false);assertThat(result.get("error")).isEqualTo("Не удалось записать конфигурацию");
    }
}
