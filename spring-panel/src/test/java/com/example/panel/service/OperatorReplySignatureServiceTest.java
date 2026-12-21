package com.example.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.example.panel.entity.Channel;
import com.example.panel.repository.PanelUserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

class OperatorReplySignatureServiceTest {
    PanelUserRepository users;
    JdbcTemplate jdbc;
    OperatorReplySignatureService signatures;
    Channel channel;

    @BeforeEach void fixture() {
        users=mock(PanelUserRepository.class);jdbc=mock(JdbcTemplate.class);
        signatures=new OperatorReplySignatureService(users,new ObjectMapper(),jdbc);
        channel=new Channel();channel.setId(10L);channel.setPlatform("telegram");
        channel.setDeliverySettings("{\"operator_signature_enabled\":true}");
    }

    PanelUserRepository.EmployeeProfile profile(long id,String login,String name) {
        return new PanelUserRepository.EmployeeProfile(id,login,name,null,null,null,null,null,false);
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings={"{}","null","[]","not-json","{\"operator_signature_enabled\":false}",
        "{\"operator_signature_enabled\":\"true\"}","{\"operator_signature_enabled\":1}"})
    void missingOrInvalidOptionPreservesTextWithoutLookingUpEmployees(String config) {
        channel.setDeliverySettings(config);
        assertThat(signatures.sign(channel,"alice","  First\nSecond 😀  ")).isEqualTo("  First\nSecond 😀  ");
        assertThat(signatures.signExisting(channel,42L,"raw",77L,"changed")).isEqualTo("changed");
        verifyNoInteractions(users,jdbc);
    }

    @Test void usesFullNameAndExactlyOneNewlineWithoutChangingContent() {
        when(users.findEmployeeProfile("alice")).thenReturn(Optional.of(profile(7,"alice"," Анна Иванова ")));
        assertThat(signatures.sign(channel,"alice","  First\nSecond 😀  ")).isEqualTo("Анна Иванова:\n  First\nSecond 😀  ");
        verifyNoInteractions(jdbc);
    }

    @Test void aDifferentChannelDoesNotInheritTheOption() {
        var other=new Channel();other.setId(11L);
        when(users.findEmployeeProfile("alice")).thenReturn(Optional.of(profile(7,"alice","Анна")));
        assertThat(signatures.sign(channel,"alice","Text")).isEqualTo("Анна:\nText");
        assertThat(signatures.sign(other,"alice","Text")).isEqualTo("Text");
        verify(users,times(1)).findEmployeeProfile("alice");
    }

    @Test void blankFullNameFallsBackToTheOriginalLogin() {
        when(users.findEmployeeProfile("alice")).thenReturn(Optional.of(profile(7,"alice"," ")));
        assertThat(signatures.sign(channel,"alice","Text")).isEqualTo("alice:\nText");
    }

    @Test void nameControlsCannotInjectExtraHeaderLines() {
        when(users.findEmployeeProfile("alice")).thenReturn(Optional.of(profile(7,"alice","Анна\r\nИванова\u2028")));
        assertThat(signatures.sign(channel,"alice","Text")).isEqualTo("Анна Иванова:\nText");
    }

    @Test void keepsTheNameForACaptionlessFile() {
        when(users.findEmployeeProfile("alice")).thenReturn(Optional.of(profile(7,"alice","Анна")));
        assertThat(signatures.sign(channel,"alice",null)).isEqualTo("Анна:\n");
    }

    @Test void doesNotStripTextThatAlreadyLooksLikeASignature() {
        when(users.findEmployeeProfile("alice")).thenReturn(Optional.of(profile(7,"alice","Анна")));
        assertThat(signatures.sign(channel,"alice","Анна:\noriginal text")).isEqualTo("Анна:\nАнна:\noriginal text");
    }

    @Test void boundActorUsesTheNumericAccountAndNeverResolvesAReplacementByLogin() {
        when(users.findEmployeeProfile(7L)).thenReturn(Optional.of(profile(7,"alice","Анна")));
        assertThat(signatures.sign(channel,7L,"alice","Text")).isEqualTo("Анна:\nText");
        when(users.findEmployeeProfile(7L)).thenReturn(Optional.empty());
        assertThat(signatures.sign(channel,7L,"alice","Text")).isEqualTo("alice:\nText");
        verify(users,never()).findEmployeeProfile(anyString());
    }

    @Test void mismatchedNumericSnapshotCannotBorrowAnotherName() {
        when(users.findEmployeeProfile(7L)).thenReturn(Optional.of(profile(8,"alice","Другой сотрудник")));
        assertThat(signatures.sign(channel,7L,"alice","Text")).isEqualTo("alice:\nText");
    }

    @Test void noHumanActorDoesNotAddAGenericSignatureToSystemMessages() {
        assertThat(signatures.sign(channel,null,"Text")).isEqualTo("Text");verifyNoInteractions(users,jdbc);
    }
}
