package com.example.supportbot.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.example.supportbot.config.BotIntegrationTransportMode;
import com.example.supportbot.entity.*;
import com.example.supportbot.repository.*;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

class TicketAutoCloseReplyTest {
    TicketService service;
    Ticket ticket;
    TicketActive active;
    ChatHistory reply;
    ChatHistoryRepository history;
    AutoCloseFollowUpTaskSupport followUp;
    final OffsetDateTime old = OffsetDateTime.now().minusDays(3);

    @BeforeEach void fixture() {
        var tickets = mock(TicketRepository.class);
        var activeTickets = mock(TicketActiveRepository.class);
        history = mock(ChatHistoryRepository.class); followUp = mock(AutoCloseFollowUpTaskSupport.class);
        var channel = new Channel(); channel.setId(55L);
        ticket = new Ticket(); var id = new TicketId(); id.setUserId(42L); id.setTicketId("reply");
        ticket.setId(id); ticket.setChannel(channel); ticket.setStatus("open");
        active = new TicketActive(); active.setTicketId("reply"); active.setLastSeen(old);
        when(activeTickets.findAll()).thenReturn(List.of(active));
        when(tickets.findByIdTicketId("reply")).thenReturn(Optional.of(ticket));
        reply = new ChatHistory(); reply.setSender("operator"); reply.setMessage("reply");
        reply.setTimestamp(old.toString()); reply.setChannel(channel); reply.setUserId(42L);
        when(history.findTopByTicketIdAndSenderInOrderByIdDesc(eq("reply"), anyCollection())).thenReturn(Optional.of(reply));
        service = spy(new TicketService(tickets, mock(TicketMessageRepository.class), mock(PendingFeedbackRequestRepository.class),
            mock(TicketSpanRepository.class), activeTickets, history, mock(ChatHistoryService.class), mock(FeedbackRepository.class),
            followUp, mock(UiEventOutboxService.class), mock(TicketAttributeService.class), mock(InboundClientMessagePublisher.class),
            new BotIntegrationTransportMode(new MockEnvironment().withProperty("app.integration.transport.mode", "jdbc")),
            mock(ConversationTicketCreatedPublisher.class), mock(PanelTicketReadClient.class), mock(PanelTicketWriteClient.class)));
        doReturn(true).when(service).closeTicket(anyString(), anyString(), anyString());
    }

    void remainsOpen() {
        assertThat(service.closeInactiveTickets(Duration.ofDays(1))).isZero();
        verify(service, never()).closeTicket(anyString(), anyString(), anyString());
        verifyNoInteractions(followUp);
    }

    @Test void noHistoryDoesNotAuthorizeClosing() {
        when(history.findTopByTicketIdAndSenderInOrderByIdDesc(eq("reply"), anyCollection())).thenReturn(Optional.empty());
        remainsOpen();
    }

    @ParameterizedTest @ValueSource(strings = {"client", "ai_agent"})
    void latestMessageNeedsAHumanReply(String sender) { reply.setSender(sender); remainsOpen(); }

    @Test void reopenedTicketCannotReuseEarlierReply() { ticket.setLastReopenAt(old.plusHours(1)); remainsOpen(); }
    @Test void malformedTimeCannotFallBackToLastSeen() { reply.setTimestamp("not-a-date"); remainsOpen(); }
    @Test void deletedStaffReplyDoesNotCount() { reply.setDeletedAt(old); remainsOpen(); }
    @Test void emptyStaffEntryDoesNotCount() { reply.setMessage(""); remainsOpen(); }
    @Test void otherClientDoesNotSupplyAReply() { reply.setUserId(43L); remainsOpen(); }
    @Test void otherChannelDoesNotSupplyAReply() { var channel = new Channel(); channel.setId(56L); reply.setChannel(channel); remainsOpen(); }
    @Test void recentReplyStillWaits() { reply.setTimestamp(OffsetDateTime.now().minusHours(1).toString()); remainsOpen(); }
    @Test void recentActivityStillWaits() { active.setLastSeen(OffsetDateTime.now().minusHours(1)); remainsOpen(); }

    @ParameterizedTest @ValueSource(strings = {"operator", "support", "admin"})
    void staffReplyAllowsNormalAutoClose(String sender) {
        reply.setSender(sender);
        assertThat(service.closeInactiveTickets(Duration.ofDays(1))).isEqualTo(1);
        verify(service).closeTicket("reply", "auto_close", "inactivity");
        verify(followUp).createTaskForAutoClosedDialog("reply");
    }

    @Test void staffFileIsAlsoAReply() {
        reply.setMessage(""); reply.setAttachment("file-key"); reply.setMessageType("document");
        assertThat(service.closeInactiveTickets(Duration.ofDays(1))).isEqualTo(1);
    }
}
