package com.example.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.example.panel.entity.Channel;
import com.example.panel.repository.PanelUserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

class DialogReplySignatureTest {
    DialogReplyTargetService targets;
    DialogReplyTransportService transport;
    PanelUserRepository users;
    OperatorReplySignatureService signatures;
    DialogReplyService replies;
    Channel channel;
    final DialogReplyTarget target=new DialogReplyTarget(42L,10L);

    @BeforeEach void fixture() {
        targets=mock(DialogReplyTargetService.class);transport=mock(DialogReplyTransportService.class);
        users=mock(PanelUserRepository.class);
        signatures=new OperatorReplySignatureService(users,new ObjectMapper(),mock(JdbcTemplate.class));
        replies=new DialogReplyService(targets,transport,mock(DialogResponsibilityService.class),
            mock(ProviderDeliveryLedgerService.class),null,signatures);
        channel=new Channel();channel.setId(10L);channel.setPlatform("telegram");channel.setToken("fixture-only");
        channel.setDeliverySettings("{\"operator_signature_enabled\":true}");
        when(targets.loadReplyTarget("raw")).thenReturn(Optional.of(target));
        when(targets.hasReplyTargetOwner("raw",target)).thenReturn(true);
        when(transport.loadChannel(10L)).thenReturn(Optional.of(channel));
        when(users.findEmployeeProfile("alice")).thenReturn(Optional.of(
            new PanelUserRepository.EmployeeProfile(7L,"alice","Анна Иванова",null,null,null,null,null,false)));
        when(transport.sendText(any(),anyLong(),anyString(),any())).thenReturn(DialogReplyTransportService.DialogReplyTransportResult.success(77L,1L));
    }

    @ParameterizedTest @ValueSource(strings={"telegram","vk","max"})
    void signsOnlyTheProviderPayloadAndKeepsTheOriginalHistory(String platform) {
        channel.setPlatform(platform);
        assertThat(replies.sendReply("raw","Text",null,"alice").success()).isTrue();
        verify(transport).sendText(channel,42L,"Анна Иванова:\nText",null);
        verify(targets).logOutgoingMessage(target,"raw","Text","operator_message",77L,null,"operator","alice");
    }

    @Test void disabledChannelStillSendsTheOriginalText() {
        channel.setDeliverySettings("{\"operator_signature_enabled\":false}");
        assertThat(replies.sendReply("raw","Text",null,"alice").success()).isTrue();
        verify(transport).sendText(channel,42L,"Text",null);verifyNoInteractions(users);
    }

    @Test void aiMessagesAreNeverSignedAsTheHumanOperator() {
        assertThat(replies.sendReply("raw","AI reply",null,"alice","ai_agent").success()).isTrue();
        verify(transport).sendText(channel,42L,"AI reply",null);verifyNoInteractions(users);
    }

    @Test void signsFileCaptionAndLeavesStoredCaptionAndBytesAlone() throws Exception {
        var file=new MockMultipartFile("file","document.bin","application/octet-stream",new byte[]{1,2,3});
        when(transport.sendMedia(any(),anyLong(),any(),anyString(),anyString(),any()))
            .thenReturn(DialogReplyTransportService.DialogReplyTransportResult.success(78L,1L));
        assertThat(replies.sendMediaReply("raw",file,"Caption",null,"alice","key","document.bin","application/octet-stream",3L).success()).isTrue();
        verify(transport).sendMedia(channel,42L,file,"Анна Иванова:\nCaption","document.bin",null);
        verify(targets).logOutgoingMediaMessage(target,"raw","Caption","key","document.bin","application/octet-stream",3L,
            "document",78L,null,"alice");
        assertThat(file.getBytes()).containsExactly(1,2,3);
    }

    @Test void actualProviderRejectionSurvivesWithoutTruncationOrRetry() {
        var failure=new DialogReplyTransportService.DialogReplyTransportResult("Telegram: HTTP 413 — proxy limit 73 MiB",null);
        when(transport.sendText(any(),anyLong(),anyString(),any())).thenReturn(failure);
        var result=replies.sendReply("raw","x".repeat(5000),null,"alice");
        assertThat(result.success()).isFalse();assertThat(result.error()).contains("413","73 MiB");
        verify(transport,times(1)).sendText(channel,42L,"Анна Иванова:\n"+"x".repeat(5000),null);
        verify(targets,never()).logOutgoingMessage(any(),any(),any(),any(),any(),any(),any(),any());
    }

    @Test void administratorEditUsesTheOriginalAuthorResolverAndKeepsRawEditedText() {
        var original=mock(OperatorReplySignatureService.class);
        var service=new DialogReplyService(targets,transport,mock(DialogResponsibilityService.class),
            mock(ProviderDeliveryLedgerService.class),null,original);
        when(targets.hasOperatorMessageOwner("raw",target,77L)).thenReturn(true);
        when(original.signExisting(channel,42L,"raw",77L,"Changed")).thenReturn("Анна Иванова:\nChanged");
        when(transport.editTelegramMessage(channel,42L,77L,"Анна Иванова:\nChanged"))
            .thenReturn(DialogReplyTransportService.DialogReplyTransportResult.success(77L,1L));
        when(targets.markOperatorMessageEdited("raw",77L,"Changed",target)).thenReturn(1);
        assertThat(service.editOperatorMessage("raw",77L,"Changed","admin").success()).isTrue();
        verify(original).signExisting(channel,42L,"raw",77L,"Changed");
        verify(original,never()).sign(any(),anyString(),anyString());
        verify(targets).markOperatorMessageEdited("raw",77L,"Changed",target);
    }
}
