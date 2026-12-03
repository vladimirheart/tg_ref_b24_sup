package com.example.supportbot.service;

import com.example.supportbot.config.IntegrationRabbitProperties;
import com.example.supportbot.entity.Channel;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConversationTicketCreatedPublisherTest {

    @Test
    void allProvidersTransportTheSameFrozenBusinessSelection() {
        var outbox=mock(IntegrationTransportOutboxService.class);
        when(outbox.enqueueConversationTicketCreated(any(),any())).thenReturn(true);
        var publisher=new ConversationTicketCreatedPublisher(outbox,new IntegrationRabbitProperties());
        for(String platform:List.of("telegram","vk","max")) {
            var channel=new Channel();channel.setId(25L);channel.setPlatform(platform);
            var command=new ConversationTicketCreationCommand(901L,"client","client","Client",
                Map.of("free","answer"),List.of(),List.of(),channel,OffsetDateTime.now(),"event-"+platform,
                7L,"BUSINESS","USER_SELECTION","q-a","a".repeat(64),"c".repeat(64));
            assertThat(publisher.publish(command,"ticket-"+platform,"Display only",null,null,null,"Help")).isTrue();
        }
        var events=ArgumentCaptor.forClass(ConversationTicketCreatedEvent.class);
        verify(outbox,times(3)).enqueueConversationTicketCreated(events.capture(),any());
        assertThat(events.getAllValues()).allSatisfy(event -> {
            assertThat(event.receiptDelivery()).isEqualTo("PARENT_V1");
            assertThat(event.businessId()).isEqualTo(7L);
            assertThat(event.scopeKind()).isEqualTo("BUSINESS");
            assertThat(event.scopeSelectionSource()).isEqualTo("USER_SELECTION");
            assertThat(event.questionTemplateId()).isEqualTo("q-a");
            assertThat(event.templateSha256()).isEqualTo("a".repeat(64));
            assertThat(event.catalogSha256()).isEqualTo("c".repeat(64));
        });
    }

    @Test
    void transportsTheQuestionnaireVersionSelectedByTheSession() {
        IntegrationTransportOutboxService outbox = mock(IntegrationTransportOutboxService.class);
        when(outbox.enqueueConversationTicketCreated(any(), any())).thenReturn(true);
        ConversationTicketCreatedPublisher publisher = new ConversationTicketCreatedPublisher(
            outbox, new IntegrationRabbitProperties());
        Channel channel = new Channel();
        channel.setId(25L);
        for (String platform : List.of("telegram", "vk", "max")) {
            channel.setPlatform(platform);
            ConversationTicketCreationCommand command = new ConversationTicketCreationCommand(
                901L, "client", "client", "Client", Map.of(), List.of(), List.of(), channel,
                OffsetDateTime.parse("2026-10-16T10:00:00Z"), "message:" + platform, null,
                "GENERAL", "GENERAL_CHANNEL", "q-general", "a".repeat(64));
            assertThat(publisher.publish(command, "T-" + platform, "", "", "", "", "Help")).isTrue();
        }
        ArgumentCaptor<ConversationTicketCreatedEvent> events =
            ArgumentCaptor.forClass(ConversationTicketCreatedEvent.class);
        verify(outbox, times(3)).enqueueConversationTicketCreated(events.capture(), any());
        assertThat(events.getAllValues()).extracting(ConversationTicketCreatedEvent::platform)
            .containsExactly("telegram", "vk", "max");
        for (ConversationTicketCreatedEvent event : events.getAllValues()) {
            assertThat(event.questionTemplateId()).isEqualTo("q-general");
            assertThat(event.templateSha256()).isEqualTo("a".repeat(64));
            assertThat(event.scopeSelectionSource()).isEqualTo("GENERAL_CHANNEL");
        }
    }

    @Test
    void preservesExplicitOwnerInEventAndLeavesLegacyCommandUnassigned() {
        IntegrationTransportOutboxService outbox = mock(IntegrationTransportOutboxService.class);
        IntegrationRabbitProperties properties = new IntegrationRabbitProperties();
        when(outbox.enqueueConversationTicketCreated(any(), any())).thenReturn(true);
        ConversationTicketCreatedPublisher publisher = new ConversationTicketCreatedPublisher(outbox, properties);
        Channel channel = new Channel();
        channel.setId(25L);
        channel.setPlatform("telegram");
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-10-15T10:00:00Z");
        ConversationTicketCreationCommand scoped = new ConversationTicketCreationCommand(
            901L, "tg-901", "client", "Client", Map.of("problem", "Help"), List.of(), List.of(),
            channel, startedAt, "message:901:1", 51L);
        ConversationTicketCreationCommand legacy = new ConversationTicketCreationCommand(
            901L, "tg-901", "client", "Client", Map.of("problem", "Help"), List.of(), List.of(),
            channel, startedAt, "message:901:2");
        ConversationTicketCreationCommand general = new ConversationTicketCreationCommand(
            901L, "tg-901", "client", "Client", Map.of("problem", "Help"), List.of(), List.of(),
            channel, startedAt, "message:901:3", null, "GENERAL", "USER_SELECTION");

        assertThat(publisher.publish(scoped, "T-1", "Legacy", "", "", "", "Help")).isTrue();
        assertThat(publisher.publish(legacy, "T-2", "Legacy", "", "", "", "Help")).isTrue();
        assertThat(publisher.publish(general, "T-3", "", "", "", "", "Help")).isTrue();

        ArgumentCaptor<ConversationTicketCreatedEvent> events =
            ArgumentCaptor.forClass(ConversationTicketCreatedEvent.class);
        verify(outbox, times(3)).enqueueConversationTicketCreated(events.capture(), any());
        assertThat(events.getAllValues()).extracting(ConversationTicketCreatedEvent::businessId)
            .containsExactly(51L, null, null);
        assertThat(events.getAllValues()).extracting(ConversationTicketCreatedEvent::business)
            .containsExactly("Legacy", "Legacy", "");
        assertThat(events.getAllValues()).extracting(ConversationTicketCreatedEvent::scopeKind)
            .containsExactly(null, null, "GENERAL");
        assertThat(events.getAllValues()).extracting(ConversationTicketCreatedEvent::scopeSelectionSource)
            .containsExactly(null, null, "USER_SELECTION");
    }
}
