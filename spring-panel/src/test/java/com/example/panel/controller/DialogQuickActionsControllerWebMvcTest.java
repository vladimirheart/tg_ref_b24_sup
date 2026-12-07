package com.example.panel.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.panel.model.dialog.DialogParticipantDto;
import com.example.panel.service.DialogAuthorizationService;
import com.example.panel.service.DialogQuickActionService;
import com.example.panel.service.DialogResolveResult;
import com.example.panel.service.DialogReplyService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DialogQuickActionsController.class)
@AutoConfigureMockMvc
class DialogQuickActionsControllerWebMvcTest {

    @Test
    void businessReopenFromQueryUsesScopedWorkflowAndAuthentication() throws Exception {
        String raw = " raw/Ю?#+ ";
        when(dialogQuickActionService.requiresBusinessWorkflow(raw, "operator")).thenReturn(true);
        when(dialogQuickActionService.reopenBusinessTicket(eq(raw), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new DialogResolveResult(true, true, null));
        mockMvc.perform(post("/api/dialog-ticket/reopen").param("ticketId", raw)
                .with(user("operator")).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(true));
        verify(dialogQuickActionService).reopenBusinessTicket(eq(raw),
                org.mockito.ArgumentMatchers.argThat(auth -> "operator".equals(auth.getName())));
        verify(dialogQuickActionService, org.mockito.Mockito.never()).reopenTicket(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void businessReopenConflictIsNotReportedAsMissingDialogAndDoesNotRetry() throws Exception {
        when(dialogQuickActionService.requiresBusinessWorkflow("raw", "operator")).thenReturn(true);
        when(dialogQuickActionService.reopenBusinessTicket(eq("raw"), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new DialogResolveResult(false, true, "business_work_changed"));
        mockMvc.perform(post("/api/dialog-ticket/reopen").param("ticketId", "raw")
                .with(user("operator")).with(csrf())).andExpect(status().isConflict());
        verify(dialogQuickActionService, org.mockito.Mockito.times(1)).reopenBusinessTicket(eq("raw"), org.mockito.ArgumentMatchers.any());
        verify(dialogQuickActionService, org.mockito.Mockito.never()).reopenTicket(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void businessReopenRequiresTheExistingPermissionAndCsrf() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("reopen"), eq("raw")))
                .thenReturn(ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("success", false)));
        mockMvc.perform(post("/api/dialog-ticket/reopen").param("ticketId", "raw")
                .with(user("operator")).with(csrf())).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/dialog-ticket/reopen").param("ticketId", "raw")
                .with(user("operator"))).andExpect(status().isForbidden());
        org.mockito.Mockito.verifyNoInteractions(dialogQuickActionService);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DialogQuickActionService dialogQuickActionService;

    @MockitoBean
    private DialogAuthorizationService dialogAuthorizationService;

    @Test
    void replyReturnsTimestampAndResponsibleOnSuccess() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("reply"), eq("T-600")))
            .thenReturn(null);
        when(dialogQuickActionService.sendReply("T-600", "Принято", 123L, "operator"))
            .thenReturn(new DialogReplyService.DialogReplyResult(true, null, "2026-04-20T08:10:00Z", 456L, "operator"));

        mockMvc.perform(post("/api/dialogs/T-600/reply")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "message": "Принято",
                      "replyToTelegramId": 123
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.timestamp").value("2026-04-20T08:10:00Z"))
            .andExpect(jsonPath("$.responsible").value("operator"))
            .andExpect(jsonPath("$.telegramMessageId").value(456));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-600", "reply", "success", "message_sent");
    }

    @Test
    void replyReturnsBadRequestWhenServiceReturnsDomainError() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("reply"), eq("T-600ERR")))
            .thenReturn(null);
        when(dialogQuickActionService.sendReply("T-600ERR", "Не отправилось", null, "operator"))
            .thenReturn(new DialogReplyService.DialogReplyResult(false, "transport_error", null, null, null));

        mockMvc.perform(post("/api/dialogs/T-600ERR/reply")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "message": "Не отправилось"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("transport_error"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-600ERR", "reply", "error", "transport_error");
    }

    @Test
    void resolveReturnsNotFoundWhenDialogDoesNotExist() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("quick_close"), eq("T-601")))
            .thenReturn(null);
        when(dialogQuickActionService.resolveTicket("T-601", "operator", List.of("billing")))
            .thenReturn(new DialogResolveResult(false, false, null));

        mockMvc.perform(post("/api/dialogs/T-601/resolve")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "categories": ["billing"]
                    }
                    """))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-601", "quick_close", "not_found", "Диалог не найден");
    }

    @Test
    void takeReturnsForbiddenWhenPermissionDenied() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("take"), eq("T-602")))
            .thenReturn(ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("success", false, "error", "Недостаточно прав для выполнения действия")));

        mockMvc.perform(post("/api/dialogs/T-602/take")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Недостаточно прав для выполнения действия"));
    }

    @Test
    void takeReturnsNotFoundWhenDialogMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("take"), eq("T-602NF")))
            .thenReturn(null);
        when(dialogQuickActionService.takeTicket("T-602NF", "operator"))
            .thenReturn(new DialogQuickActionService.DialogTakeResult(false, false, null, null));

        mockMvc.perform(post("/api/dialogs/T-602NF/take")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-602NF", "take", "not_found", "Диалог не найден");
    }

    @Test
    void takeReturnsSuccessNoopWhenDialogAlreadyAssignedToOperator() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("take"), eq("T-602OWN")))
            .thenReturn(null);
        when(dialogQuickActionService.takeTicket("T-602OWN", "operator"))
            .thenReturn(new DialogQuickActionService.DialogTakeResult(true, false, "Operator Display", null));

        mockMvc.perform(post("/api/dialogs/T-602OWN/take")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.changed").value(false))
            .andExpect(jsonPath("$.responsible").value("Operator Display"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-602OWN", "take", "success", "already_assigned_to_operator");
    }

    @Test
    void takeReturnsBadRequestWhenDialogClosed() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("take"), eq("T-602C")))
            .thenReturn(null);
        when(dialogQuickActionService.takeTicket("T-602C", "operator"))
            .thenReturn(new DialogQuickActionService.DialogTakeResult(true, false, "Closed Owner", "Взять в работу можно только открытый диалог"));

        mockMvc.perform(post("/api/dialogs/T-602C/take")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Взять в работу можно только открытый диалог"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-602C", "take", "error", "Взять в работу можно только открытый диалог");
    }

    @Test
    void queryResolveRoutesBusinessCloseWithTheOriginalAuthenticationAndCategories() throws Exception {
        String id=" R/Ю?#+ ";
        when(dialogQuickActionService.requiresBusinessWorkflow(id,"operator")).thenReturn(true);
        when(dialogQuickActionService.resolveBusinessTicket(eq(id),org.mockito.ArgumentMatchers.any(),eq(List.of("A, B","C"))))
            .thenReturn(new DialogResolveResult(true,true,null));
        mockMvc.perform(post("/api/dialog-ticket/resolve").param("ticketId",id).with(user("operator")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"categories\":[\"A, B\",\"C\"]}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(true));
        verify(dialogQuickActionService,org.mockito.Mockito.never()).resolveTicket(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any());
        verify(dialogQuickActionService).resolveBusinessTicket(eq(id),org.mockito.ArgumentMatchers.argThat(auth->auth!=null && auth.getName().equals("operator")),eq(List.of("A, B","C")));
    }
    @Test
    void businessCloseConflictDoesNotFallBackToLegacy() throws Exception {
        when(dialogQuickActionService.requiresBusinessWorkflow("T-B","operator")).thenReturn(true);
        when(dialogQuickActionService.resolveBusinessTicket(eq("T-B"),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any()))
            .thenReturn(new DialogResolveResult(false,true,"business_work_changed"));
        mockMvc.perform(post("/api/dialog-ticket/resolve").param("ticketId","T-B").with(user("operator")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"categories\":[\"A\"]}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.success").value(false));
        verify(dialogQuickActionService,org.mockito.Mockito.never()).resolveTicket(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any());
    }
    @Test
    void businessCloseNotFoundDoesNotFallBackToLegacy() throws Exception {
        when(dialogQuickActionService.requiresBusinessWorkflow("T-B","operator")).thenReturn(true);
        when(dialogQuickActionService.resolveBusinessTicket(eq("T-B"),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any()))
            .thenReturn(new DialogResolveResult(false,false,null));
        mockMvc.perform(post("/api/dialog-ticket/resolve").param("ticketId","T-B").with(user("operator")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"categories\":[\"A\"]}"))
            .andExpect(status().isNotFound());
        verify(dialogQuickActionService,org.mockito.Mockito.never()).resolveTicket(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any());
    }

    @Test
    void resolveReturnsBadRequestWhenServiceReturnsDomainError() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("quick_close"), eq("T-603")))
            .thenReturn(null);
        when(dialogQuickActionService.resolveTicket("T-603", "operator", null))
            .thenReturn(new DialogResolveResult(false, true, "already_closed"));

        mockMvc.perform(post("/api/dialogs/T-603/resolve")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("already_closed"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-603", "quick_close", "error", "already_closed");
    }

    @Test
    void categoriesAcceptsNullRequestBodyAndUsesEmptyList() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("categories"), eq("T-604")))
            .thenReturn(null);
        when(dialogQuickActionService.updateCategories("T-604", "operator", List.of()))
            .thenReturn(new DialogQuickActionService.DialogCategoryUpdateResult(true, List.of()));

        mockMvc.perform(post("/api/dialogs/T-604/categories")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.categories").isArray());

        verify(dialogQuickActionService).updateCategories("T-604", "operator", List.of());
        verify(dialogAuthorizationService).logDialogAction("operator", "T-604", "categories", "success", "categories_cleared");
    }

    @Test
    void categoriesReturnsNotFoundWhenDialogMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("categories"), eq("T-604NF")))
            .thenReturn(null);
        when(dialogQuickActionService.updateCategories("T-604NF", "operator", List.of("billing")))
            .thenReturn(new DialogQuickActionService.DialogCategoryUpdateResult(false, List.of()));

        mockMvc.perform(post("/api/dialogs/T-604NF/categories")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "categories": ["billing"]
                    }
                    """))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-604NF", "categories", "not_found", "Диалог не найден");
    }

    @Test
    void categoriesUpdateBusinessDialogWithoutTechnicalCardRedirect() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("categories"), eq("T-BUSINESS")))
            .thenReturn(null);
        when(dialogQuickActionService.requiresBusinessWorkflow("T-BUSINESS", "operator")).thenReturn(true);
        when(dialogQuickActionService.updateBusinessCategories(eq("T-BUSINESS"), org.mockito.ArgumentMatchers.any(), eq(List.of("billing"))))
            .thenReturn(new DialogQuickActionService.BusinessCategoryUpdateResult(true, true, true, true, List.of("billing")));

        mockMvc.perform(post("/api/dialogs/T-BUSINESS/categories")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"categories\":[\"billing\"]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.categories[0]").value("billing"));

        verify(dialogQuickActionService).updateBusinessCategories(eq("T-BUSINESS"), org.mockito.ArgumentMatchers.any(), eq(List.of("billing")));
        verify(dialogAuthorizationService).logDialogAction("operator", "T-BUSINESS", "categories", "success", "categories_updated");
    }

    @Test
    void spamReturnsBadRequestWhenClientCannotBeResolved() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("mark_spam"), eq("T-604A")))
            .thenReturn(null);
        when(dialogQuickActionService.markClientAsSpam("T-604A", "operator", "Спам в диалоге"))
            .thenReturn(new DialogQuickActionService.DialogSpamResult(true, false, "Не удалось определить клиента для блокировки", null, List.of()));

        mockMvc.perform(post("/api/dialogs/T-604A/spam")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "reason": "Спам в диалоге"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Не удалось определить клиента для блокировки"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-604A", "mark_spam", "error", "Не удалось определить клиента для блокировки");
    }

    @Test
    void spamReturnsNotFoundWhenDialogMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("mark_spam"), eq("T-604NF")))
            .thenReturn(null);
        when(dialogQuickActionService.markClientAsSpam("T-604NF", "operator", "Спам"))
            .thenReturn(new DialogQuickActionService.DialogSpamResult(false, false, "Диалог не найден", null, List.of()));

        mockMvc.perform(post("/api/dialogs/T-604NF/spam")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "reason": "Спам"
                    }
                    """))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-604NF", "mark_spam", "not_found", "Диалог не найден");
    }

    @Test
    void spamReturnsCategoriesAndUserIdOnSuccess() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("mark_spam"), eq("T-604B")))
            .thenReturn(null);
        when(dialogQuickActionService.markClientAsSpam("T-604B", "operator", "Спам"))
            .thenReturn(new DialogQuickActionService.DialogSpamResult(true, true, null, "77", List.of("billing", "Спам")));

        mockMvc.perform(post("/api/dialogs/T-604B/spam")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "reason": "Спам"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.updated").value(true))
            .andExpect(jsonPath("$.userId").value("77"))
            .andExpect(jsonPath("$.categories[0]").value("billing"))
            .andExpect(jsonPath("$.categories[1]").value("Спам"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-604B", "mark_spam", "success", "blacklisted_user=77");
    }

    @Test void businessSpamFromTheQueryRouteUsesTheAuthenticatedBusinessWorkflow() throws Exception {
        when(dialogQuickActionService.requiresBusinessWorkflow("T-BUSINESS","operator")).thenReturn(true);
        when(dialogQuickActionService.markBusinessClientAsSpam(eq("T-BUSINESS"),org.mockito.ArgumentMatchers.any(),eq("Spam")))
            .thenReturn(new DialogQuickActionService.DialogSpamResult(true,true,null,"77",List.of("Спам")));
        mockMvc.perform(post("/api/dialog-ticket/spam").param("ticketId","T-BUSINESS")
                .with(user("operator")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Spam\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.userId").value("77"));
        verify(dialogQuickActionService).markBusinessClientAsSpam(eq("T-BUSINESS"),
            org.mockito.ArgumentMatchers.argThat(actor->actor!=null&&actor.getName().equals("operator")),eq("Spam"));
        verify(dialogQuickActionService,org.mockito.Mockito.never()).markClientAsSpam(
            org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any());
    }

    @Test
    void snoozeRejectsMissingOrInvalidDuration() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_snooze"), eq("snooze"), eq("T-605")))
            .thenReturn(null);

        mockMvc.perform(post("/api/dialogs/T-605/snooze")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Некорректная длительность snooze"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-605", "snooze", "error", "Некорректная длительность snooze");
    }

    @Test
    void snoozeReturnsSuccessForValidDuration() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_snooze"), eq("snooze"), eq("T-605OK")))
            .thenReturn(null);
        when(dialogQuickActionService.snoozeTicket("T-605OK", "operator", 15))
            .thenReturn(new DialogQuickActionService.DialogSnoozeResult(true, 15, null));

        mockMvc.perform(post("/api/dialogs/T-605OK/snooze")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "minutes": 15
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-605OK", "snooze", "success", "minutes=15");
    }

    @Test
    void snoozeReturnsNotFoundWhenDialogMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_snooze"), eq("snooze"), eq("T-605NF")))
            .thenReturn(null);
        when(dialogQuickActionService.snoozeTicket("T-605NF", "operator", 15))
            .thenReturn(new DialogQuickActionService.DialogSnoozeResult(false, 15, null));

        mockMvc.perform(post("/api/dialogs/T-605NF/snooze")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "minutes": 15
                    }
                    """))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-605NF", "snooze", "not_found", "Диалог не найден");
    }

    @Test
    void snoozeReturnsBadRequestWhenDialogClosed() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_snooze"), eq("snooze"), eq("T-605C")))
            .thenReturn(null);
        when(dialogQuickActionService.snoozeTicket("T-605C", "operator", 15))
            .thenReturn(new DialogQuickActionService.DialogSnoozeResult(true, 15, "Отложить можно только открытый диалог"));

        mockMvc.perform(post("/api/dialogs/T-605C/snooze")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "minutes": 15
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Отложить можно только открытый диалог"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-605C", "snooze", "error", "Отложить можно только открытый диалог");
    }

    @Test
    void mediaReplyReturnsBadRequestWhenPayloadSignalsFailure() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("reply_media"), eq("T-606")))
            .thenReturn(null);
        when(dialogQuickActionService.sendMediaReply(eq("T-606"), org.mockito.ArgumentMatchers.any(), eq("caption"), eq(null), eq("operator"), org.mockito.ArgumentMatchers.any()))
            .thenReturn(Map.of("success", false, "error", "file_too_large"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/dialogs/T-606/media")
                .file("file", "hello".getBytes())
                .param("message", "caption")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("file_too_large"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-606", "reply_media", "error", "file_too_large");
    }

    @Test
    void mediaReplyReturnsJsonWhenServiceThrowsIOException() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("reply_media"), eq("T-606IO")))
            .thenReturn(null);
        when(dialogQuickActionService.sendMediaReply(eq("T-606IO"), org.mockito.ArgumentMatchers.any(), eq("caption"), eq(null), eq("operator"), org.mockito.ArgumentMatchers.any()))
            .thenThrow(new IOException("disk failed"));

        MockMultipartFile file = new MockMultipartFile("file", "photo.jpg", "image/jpeg", "hello".getBytes());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/dialogs/T-606IO/media")
                .file(file)
                .param("message", "caption")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Не удалось обработать файл перед отправкой."));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-606IO", "reply_media", "error", "Не удалось обработать файл перед отправкой.");
    }

    @Test
    void mediaReplyReturnsPayloadAndAuditOnSuccess() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("reply_media"), eq("T-606OK")))
            .thenReturn(null);
        when(dialogQuickActionService.sendMediaReply(eq("T-606OK"), org.mockito.ArgumentMatchers.any(), eq("caption"), eq(null), eq("operator"), org.mockito.ArgumentMatchers.any()))
            .thenReturn(Map.of(
                    "success", true,
                    "timestamp", "2026-05-21T18:09:00Z",
                    "telegramMessageId", 812L,
                    "responsible", "operator",
                    "attachment", "/api/attachments/tickets/T-606OK/reply.png",
                    "messageType", "image",
                    "message", "caption"
            ));

        MockMultipartFile file = new MockMultipartFile("file", "photo.jpg", "image/jpeg", "hello".getBytes());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/dialogs/T-606OK/media")
                .file(file)
                .param("message", "caption")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.timestamp").value("2026-05-21T18:09:00Z"))
            .andExpect(jsonPath("$.responsible").value("operator"))
            .andExpect(jsonPath("$.messageType").value("image"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-606OK", "reply_media", "success", "media_sent");
    }

    @Test
    void mediaReplyAcceptsEightMegabytesFile() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("reply_media"), eq("T-606BIG")))
            .thenReturn(null);
        when(dialogQuickActionService.sendMediaReply(eq("T-606BIG"), org.mockito.ArgumentMatchers.any(), eq("caption"), eq(null), eq("operator"), org.mockito.ArgumentMatchers.any()))
            .thenReturn(Map.of(
                    "success", true,
                    "timestamp", "2026-05-21T18:09:00Z",
                    "telegramMessageId", 913L,
                    "responsible", "operator"
            ));

        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", new byte[8 * 1024 * 1024]);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/dialogs/T-606BIG/media")
                .file(file)
                .param("message", "caption")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.telegramMessageId").value(913));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-606BIG", "reply_media", "success", "media_sent");
    }

    @Test
    void editReturnsTimestampOnSuccess() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("edit"), eq("T-607")))
            .thenReturn(null);
        when(dialogQuickActionService.editReply("T-607", 701L, "Уточнили ответ", "operator"))
            .thenReturn(new DialogReplyService.DialogReplyResult(true, null, "2026-05-21T18:10:00Z", 701L, "operator"));

        mockMvc.perform(post("/api/dialogs/T-607/edit")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "telegramMessageId": 701,
                      "message": "Уточнили ответ"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.timestamp").value("2026-05-21T18:10:00Z"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-607", "edit", "success", "message_edited");
    }

    @Test
    void editReturnsBadRequestWhenServiceReturnsError() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("edit"), eq("T-607ERR")))
            .thenReturn(null);
        when(dialogQuickActionService.editReply("T-607ERR", 701L, "Не обновилось", "operator"))
            .thenReturn(new DialogReplyService.DialogReplyResult(false, "message_not_found", null, null, null));

        mockMvc.perform(post("/api/dialogs/T-607ERR/edit")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "telegramMessageId": 701,
                      "message": "Не обновилось"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("message_not_found"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-607ERR", "edit", "error", "message_not_found");
    }

    @Test
    void deleteReturnsBadRequestWhenServiceReturnsError() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("delete"), eq("T-608")))
            .thenReturn(null);
        when(dialogQuickActionService.deleteReply("T-608", 702L, "operator"))
            .thenReturn(new DialogReplyService.DialogReplyResult(false, "message_not_found", null, null, null));

        mockMvc.perform(post("/api/dialogs/T-608/delete")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "telegramMessageId": 702
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("message_not_found"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-608", "delete", "error", "message_not_found");
    }

    @Test
    void deleteReturnsTimestampOnSuccess() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_reply"), eq("delete"), eq("T-608OK")))
            .thenReturn(null);
        when(dialogQuickActionService.deleteReply("T-608OK", 702L, "operator"))
            .thenReturn(new DialogReplyService.DialogReplyResult(true, null, "2026-05-21T18:11:00Z", 702L, "operator"));

        mockMvc.perform(post("/api/dialogs/T-608OK/delete")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "telegramMessageId": 702
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.timestamp").value("2026-05-21T18:11:00Z"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-608OK", "delete", "success", "message_deleted");
    }

    @Test
    void reopenReturnsUpdatedOnSuccess() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("reopen"), eq("T-609")))
            .thenReturn(null);
        when(dialogQuickActionService.reopenTicket("T-609", "operator"))
            .thenReturn(new DialogResolveResult(true, true, null));

        mockMvc.perform(post("/api/dialogs/T-609/reopen")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.updated").value(true));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-609", "reopen", "success", "updated");
    }

    @Test
    void reopenReturnsNotFoundWhenDialogMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("reopen"), eq("T-609NF")))
            .thenReturn(null);
        when(dialogQuickActionService.reopenTicket("T-609NF", "operator"))
            .thenReturn(new DialogResolveResult(false, false, null));

        mockMvc.perform(post("/api/dialogs/T-609NF/reopen")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-609NF", "reopen", "not_found", "Диалог не найден");
    }

    @Test
    void reopenReturnsBadRequestWhenServiceReturnsDomainError() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_close"), eq("reopen"), eq("T-609ERR")))
            .thenReturn(null);
        when(dialogQuickActionService.reopenTicket("T-609ERR", "operator"))
            .thenReturn(new DialogResolveResult(false, true, "not_closed"));

        mockMvc.perform(post("/api/dialogs/T-609ERR/reopen")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("not_closed"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-609ERR", "reopen", "error", "not_closed");
    }

    @Test
    void addParticipantReturnsChangedParticipantsOnSuccess() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("participants_add"), eq("T-610")))
            .thenReturn(null);
        when(dialogQuickActionService.addParticipant("T-610", "watcher_peer", "operator"))
            .thenReturn(new DialogQuickActionService.DialogParticipantMutationResult(
                    true,
                    true,
                    null,
                    List.of(new DialogParticipantDto("watcher_peer", "Watcher Peer", null, "ops", "operator", "2026-05-21T18:11:00Z", "operator"))
            ));

        mockMvc.perform(post("/api/dialogs/T-610/participants")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "watcher_peer"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.changed").value(true))
            .andExpect(jsonPath("$.participants[0].username").value("watcher_peer"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-610", "participants_add", "success", "participant_added");
    }

    @Test
    void addParticipantReturnsAlreadyPresentWhenMutationIsNoop() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("participants_add"), eq("T-610AP")))
            .thenReturn(null);
        when(dialogQuickActionService.addParticipant("T-610AP", "watcher_peer", "operator"))
            .thenReturn(new DialogQuickActionService.DialogParticipantMutationResult(
                    true,
                    false,
                    null,
                    List.of(new DialogParticipantDto("watcher_peer", "Watcher Peer", null, "ops", "operator", "2026-05-21T18:11:00Z", "operator"))
            ));

        mockMvc.perform(post("/api/dialogs/T-610AP/participants")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "watcher_peer"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.changed").value(false))
            .andExpect(jsonPath("$.participants[0].username").value("watcher_peer"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-610AP", "participants_add", "success", "already_present");
    }

    @Test
    void addParticipantReturnsBadRequestWhenDialogIsClosed() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("participants_add"), eq("T-610CLOSED")))
            .thenReturn(null);
        when(dialogQuickActionService.addParticipant("T-610CLOSED", "watcher_peer", "operator"))
            .thenReturn(new DialogQuickActionService.DialogParticipantMutationResult(
                    true,
                    false,
                    "К закрытому диалогу нельзя добавлять новых участников",
                    List.of()
            ));

        mockMvc.perform(post("/api/dialogs/T-610CLOSED/participants")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "watcher_peer"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("К закрытому диалогу нельзя добавлять новых участников"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-610CLOSED", "participants_add", "error", "К закрытому диалогу нельзя добавлять новых участников");
    }

    @Test
    void addParticipantReturnsBadRequestWhenTargetOperatorMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("participants_add"), eq("T-610UNKNOWN")))
            .thenReturn(null);
        when(dialogQuickActionService.addParticipant("T-610UNKNOWN", "ghost_operator", "operator"))
            .thenReturn(new DialogQuickActionService.DialogParticipantMutationResult(
                    true,
                    false,
                    "Пользователь панели не найден",
                    List.of(new DialogParticipantDto("watcher_peer", "Watcher Peer", null, "ops", "operator", "2026-05-21T18:11:00Z", "operator"))
            ));

        mockMvc.perform(post("/api/dialogs/T-610UNKNOWN/participants")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "ghost_operator"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Пользователь панели не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-610UNKNOWN", "participants_add", "error", "Пользователь панели не найден");
    }

    @Test
    void addParticipantReturnsNotFoundWhenDialogMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("participants_add"), eq("T-610NF")))
            .thenReturn(null);
        when(dialogQuickActionService.addParticipant("T-610NF", "watcher_peer", "operator"))
            .thenReturn(new DialogQuickActionService.DialogParticipantMutationResult(false, false, null, List.of()));

        mockMvc.perform(post("/api/dialogs/T-610NF/participants")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "watcher_peer"
                    }
                    """))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-610NF", "participants_add", "not_found", "Диалог не найден");
    }

    @Test
    void removeParticipantReturnsNotFoundWhenDialogMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("participants_remove"), eq("T-611")))
            .thenReturn(null);
        when(dialogQuickActionService.removeParticipant("T-611", "watcher_peer", "operator"))
            .thenReturn(new DialogQuickActionService.DialogParticipantMutationResult(false, false, null, List.of()));

        mockMvc.perform(delete("/api/dialogs/T-611/participants/watcher_peer")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-611", "participants_remove", "not_found", "Диалог не найден");
    }

    @Test
    void removeParticipantReturnsParticipantMissingWhenMutationIsNoop() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("participants_remove"), eq("T-611MISS")))
            .thenReturn(null);
        when(dialogQuickActionService.removeParticipant("T-611MISS", "ghost", "operator"))
            .thenReturn(new DialogQuickActionService.DialogParticipantMutationResult(
                    true,
                    false,
                    null,
                    List.of(new DialogParticipantDto("watcher_peer", "Watcher Peer", null, "ops", "operator", "2026-05-21T18:11:00Z", "operator"))
            ));

        mockMvc.perform(delete("/api/dialogs/T-611MISS/participants/ghost")
                .with(user("operator"))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.changed").value(false))
            .andExpect(jsonPath("$.participants[0].username").value("watcher_peer"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-611MISS", "participants_remove", "success", "participant_missing");
    }

    @Test
    void reassignReturnsResponsibleProjectionOnSuccess() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("reassign"), eq("T-612")))
            .thenReturn(null);
        when(dialogQuickActionService.reassignTicket("T-612", "watcher_peer", "operator"))
            .thenReturn(new DialogQuickActionService.DialogReassignResult(
                    true,
                    null,
                    "watcher_peer",
                    "Watcher Peer",
                    "/avatars/watcher_peer.png",
                    List.of(new DialogParticipantDto("watcher_peer", "Watcher Peer", null, "ops", "operator", "2026-05-21T18:12:00Z", "operator"))
            ));

        mockMvc.perform(post("/api/dialogs/T-612/reassign")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "watcher_peer"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.responsible").value("watcher_peer"))
            .andExpect(jsonPath("$.displayResponsible").value("Watcher Peer"))
            .andExpect(jsonPath("$.avatarUrl").value("/avatars/watcher_peer.png"))
            .andExpect(jsonPath("$.participants[0].username").value("watcher_peer"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-612", "reassign", "success", "responsible_redirected");
    }

    @Test
    void reassignReturnsBadRequestWhenDialogAlreadyAssignedToTarget() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("reassign"), eq("T-612SAME")))
            .thenReturn(null);
        when(dialogQuickActionService.reassignTicket("T-612SAME", "watcher_owner", "operator"))
            .thenReturn(new DialogQuickActionService.DialogReassignResult(
                    true,
                    "Диалог уже назначен на этого пользователя",
                    "watcher_owner",
                    "Watcher Owner",
                    "/avatars/watcher_owner.png",
                    List.of()
            ));

        mockMvc.perform(post("/api/dialogs/T-612SAME/reassign")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "watcher_owner"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог уже назначен на этого пользователя"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-612SAME", "reassign", "error", "Диалог уже назначен на этого пользователя");
    }

    @Test
    void reassignReturnsBadRequestWhenDialogIsClosed() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("reassign"), eq("T-612CLOSED")))
            .thenReturn(null);
        when(dialogQuickActionService.reassignTicket("T-612CLOSED", "watcher_peer", "operator"))
            .thenReturn(new DialogQuickActionService.DialogReassignResult(
                    true,
                    "Переадресовать можно только открытый диалог",
                    null,
                    null,
                    null,
                    List.of()
            ));

        mockMvc.perform(post("/api/dialogs/T-612CLOSED/reassign")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "watcher_peer"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Переадресовать можно только открытый диалог"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-612CLOSED", "reassign", "error", "Переадресовать можно только открытый диалог");
    }

    @Test
    void reassignReturnsBadRequestWhenTargetOperatorMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("reassign"), eq("T-612UNKNOWN")))
            .thenReturn(null);
        when(dialogQuickActionService.reassignTicket("T-612UNKNOWN", "ghost_operator", "operator"))
            .thenReturn(new DialogQuickActionService.DialogReassignResult(
                    true,
                    "Пользователь панели не найден",
                    null,
                    null,
                    null,
                    List.of(new DialogParticipantDto("watcher_peer", "Watcher Peer", null, "ops", "operator", "2026-05-21T18:12:00Z", "operator"))
            ));

        mockMvc.perform(post("/api/dialogs/T-612UNKNOWN/reassign")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "ghost_operator"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Пользователь панели не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-612UNKNOWN", "reassign", "error", "Пользователь панели не найден");
    }

    @Test
    void reassignReturnsNotFoundWhenDialogMissing() throws Exception {
        when(dialogAuthorizationService.requirePermission(org.mockito.ArgumentMatchers.any(), eq("can_assign"), eq("reassign"), eq("T-612NF")))
            .thenReturn(null);
        when(dialogQuickActionService.reassignTicket("T-612NF", "watcher_peer", "operator"))
            .thenReturn(new DialogQuickActionService.DialogReassignResult(false, null, null, null, null, List.of()));

        mockMvc.perform(post("/api/dialogs/T-612NF/reassign")
                .with(user("operator"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "watcher_peer"
                    }
                    """))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error").value("Диалог не найден"));

        verify(dialogAuthorizationService).logDialogAction("operator", "T-612NF", "reassign", "not_found", "Диалог не найден");
    }
}
