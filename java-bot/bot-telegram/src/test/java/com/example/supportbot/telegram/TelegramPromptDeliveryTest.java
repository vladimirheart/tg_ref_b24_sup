package com.example.supportbot.telegram;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.telegram.telegrambots.bots.DefaultAbsSender;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

class TelegramPromptDeliveryTest {
    private static class Endpoint implements AutoCloseable {
        final HttpServer server;
        final AtomicInteger calls=new AtomicInteger();
        Endpoint(int status,String body) throws Exception {
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/",exchange->{
                calls.incrementAndGet();exchange.getRequestBody().readAllBytes();
                byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(status,bytes.length);
                exchange.getResponseBody().write(bytes);exchange.close();
            });server.start();
        }
        String base(){return "http://127.0.0.1:"+server.getAddress().getPort()+"/bot";}
        public void close(){server.stop(0);}
    }
    private static class Sender extends DefaultAbsSender implements AutoCloseable {
        Sender(TelegramEndpointOptions options){super(options,"123:fixture");}
        public void close(){exe.shutdownNow();}
        org.telegram.telegrambots.meta.api.objects.Message send(SendMessage request)throws TelegramApiException {
            return ((TelegramEndpointOptions)getOptions()).execute(false,()->super.execute(request));
        }
    }
    private static final String OK="{\"ok\":true,\"result\":{\"message_id\":77,\"date\":123456789,\"chat\":{\"id\":1001,\"type\":\"private\"},\"text\":\"Question\"}}";
    private SendMessage question(){return SendMessage.builder().chatId(1001L).text("Question").build();}

    @Test void htmlProxyFailureDoesNotSilenceNextQuestion() throws Exception {
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(TelegramPromptDelivery.class);
        var events=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();events.start();logger.addAppender(events);
        try(var primary=new Endpoint(502,"<html>Bad gateway</html>");var fallback=new Endpoint(200,OK)) {
            var options=new TelegramEndpointOptions(primary.base(),fallback.base(),Clock.systemUTC());
            try(var sender=new Sender(options)) {
                assertThat(TelegramPromptDelivery.send(options,()->sender.send(question())).getMessageId()).isEqualTo(77);
            }
            assertThat(primary.calls).hasValue(1);assertThat(fallback.calls).hasValue(1);
        }finally{logger.detachAppender(events);events.stop();}
        assertThat(events.list).extracting(e->e.getFormattedMessage()).anyMatch(s->s.contains("attempt=1 outcome=failed api_code=502"))
            .anyMatch(s->s.contains("attempt=2 outcome=confirmed"))
            .allMatch(s->!s.contains("http://")&&!s.contains("123:fixture")&&!s.contains("1001")&&!s.contains("Question"));
    }
    @Test void reuseYesAdvancesOnceAndOnlyTheQuestionIsRepeated() throws Exception {
        try(var primary=new Endpoint(502,"<html>Bad gateway</html>");var fallback=new Endpoint(200,OK)) {
            var options=new TelegramEndpointOptions(primary.base(),fallback.base(),Clock.systemUTC());
            SupportBot bot=mock(SupportBot.class,CALLS_REAL_METHODS);
            org.springframework.test.util.ReflectionTestUtils.setField(bot,"options",options);
            var tickets=mock(com.example.supportbot.service.TicketService.class);
            org.springframework.test.util.ReflectionTestUtils.setField(bot,"ticketService",tickets);
            var user=new org.telegram.telegrambots.meta.api.objects.User();user.setId(1001L);
            var flow=java.util.List.of(
                new com.example.supportbot.settings.dto.QuestionFlowItemDto("business","text","Business",1,null,java.util.List.of()),
                new com.example.supportbot.settings.dto.QuestionFlowItemDto("problem","text","Problem",2,null,java.util.List.of()));
            var sessionType=Class.forName(SupportBot.class.getName()+"$ConversationSession");
            var constructor=sessionType.getDeclaredConstructors()[0];constructor.setAccessible(true);
            Object session=constructor.newInstance(bot,flow,1001L,user,new com.example.supportbot.settings.dto.BotSettingsDto(),null);
            org.springframework.test.util.ReflectionTestUtils.invokeMethod(session,"enableReusePrompt",java.util.Map.of("business","Saved business"));
            var message=new org.telegram.telegrambots.meta.api.objects.Message();message.setText("да");message.setFrom(user);message.setMessageId(42);
            var chat=new org.telegram.telegrambots.meta.api.objects.Chat();chat.setId(1001L);chat.setType("private");message.setChat(chat);
            try(var sender=new Sender(options)) {
                doAnswer(call->sender.send(call.getArgument(0))).when(bot).execute(org.mockito.ArgumentMatchers.any(SendMessage.class));
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(bot,"handleConversationAnswer",message,session);
            }
            assertThat(org.springframework.test.util.ReflectionTestUtils.getField(session,"answers")).isEqualTo(java.util.Map.of("business","Saved business"));
            assertThat(org.springframework.test.util.ReflectionTestUtils.getField(session,"currentIndex")).isEqualTo(1);
            var requests=org.mockito.ArgumentCaptor.forClass(SendMessage.class);verify(bot,times(2)).execute(requests.capture());
            assertThat(requests.getAllValues()).extracting(SendMessage::getText).allMatch(t->t.startsWith("Problem"));
            verifyNoInteractions(tickets);
        }
    }
    @Test void ordinaryUncertainMessageStillHasOneAttempt() throws Exception {
        try(var primary=new Endpoint(502,"<html>Bad gateway</html>");var fallback=new Endpoint(200,OK)) {
            var options=new TelegramEndpointOptions(primary.base(),fallback.base(),Clock.systemUTC());
            try(var sender=new Sender(options)) {assertThatThrownBy(()->sender.send(question())).isInstanceOf(TelegramApiException.class);}
            assertThat(primary.calls).hasValue(1);assertThat(fallback.calls).hasValue(0);
            assertThat(options.getBaseUrl()).isEqualTo(fallback.base());
        }
    }
    @ParameterizedTest @ValueSource(ints={400,401,403,409,429})
    void apiRejectionDoesNotBypassProviderRules(int code) throws Exception {
        String denied="{\"ok\":false,\"error_code\":"+code+",\"description\":\"denied\",\"parameters\":{\"retry_after\":90}}";
        try(var primary=new Endpoint(code,denied);var fallback=new Endpoint(200,OK)) {
            var options=new TelegramEndpointOptions(primary.base(),fallback.base(),Clock.systemUTC());
            try(var sender=new Sender(options)) {assertThatThrownBy(()->TelegramPromptDelivery.send(options,()->sender.send(question()))).isInstanceOf(TelegramApiException.class);}
            assertThat(primary.calls).hasValue(1);assertThat(fallback.calls).hasValue(0);assertThat(options.getBaseUrl()).isEqualTo(primary.base());
        }
    }
    @Test void exhaustedEndpointsAreBoundedToTwoAttempts() throws Exception {
        try(var primary=new Endpoint(502,"<html>Bad gateway</html>");var fallback=new Endpoint(503,"<html>Unavailable</html>")) {
            var options=new TelegramEndpointOptions(primary.base(),fallback.base(),Clock.systemUTC());
            try(var sender=new Sender(options)) {assertThatThrownBy(()->TelegramPromptDelivery.send(options,()->sender.send(question()))).isInstanceOf(TelegramApiException.class);}
            assertThat(primary.calls).hasValue(1);assertThat(fallback.calls).hasValue(1);
        }
    }
    @ParameterizedTest @ValueSource(ints={400,401,403,409,429})
    void htmlRejectionRetainsHttpCodeAndCannotTriggerFallback(int code) throws Exception {
        try(var primary=new Endpoint(code,"<html>Proxy rejected</html>");var fallback=new Endpoint(200,OK)) {
            var options=new TelegramEndpointOptions(primary.base(),fallback.base(),Clock.systemUTC());
            try(var sender=new Sender(options)) {
                assertThatThrownBy(()->TelegramPromptDelivery.send(options,()->sender.send(question())))
                    .isInstanceOfSatisfying(org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException.class,
                        failure->assertThat(failure.getErrorCode()).isEqualTo(code));
            }
            assertThat(primary.calls).hasValue(1);assertThat(fallback.calls).hasValue(0);
            assertThat(options.getBaseUrl()).isEqualTo(primary.base());
        }
    }
    @Test void sameEndpointIsNotRetried() throws Exception {
        try(var primary=new Endpoint(502,"<html>Bad gateway</html>")) {
            var options=new TelegramEndpointOptions(primary.base(),primary.base(),Clock.systemUTC());
            try(var sender=new Sender(options)) {assertThatThrownBy(()->TelegramPromptDelivery.send(options,()->sender.send(question()))).isInstanceOf(TelegramApiException.class);}
            assertThat(primary.calls).hasValue(1);
        }
    }
}
