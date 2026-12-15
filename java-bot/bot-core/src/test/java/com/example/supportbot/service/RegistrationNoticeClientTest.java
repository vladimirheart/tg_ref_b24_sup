package com.example.supportbot.service;
import static org.assertj.core.api.Assertions.*;
import com.example.supportbot.config.IntegrationPanelApiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.*;
class RegistrationNoticeClientTest {
 HttpServer server;RegistrationNoticeClient client;volatile String body;volatile int status;
 @BeforeEach void start()throws Exception{
  body="{\"channelId\":8,\"registrationNotices\":2}";status=200;
  server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/internal/api/bot/channels/8/delivery-capabilities",exchange->{
   assertThat(exchange.getRequestHeaders().getFirst("X-Iguana-Request-Signature")).isNotBlank();
   byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(status,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
  });server.start();var p=new IntegrationPanelApiProperties();p.setBaseUrl("http://127.0.0.1:"+server.getAddress().getPort());p.setToken("test-only");
  client=new RegistrationNoticeClient(p,new PanelApiRequestHeadersFactory(p),new ObjectMapper());
 }
 @AfterEach void stop(){server.stop(0);}
 @Test void exactV2ParentEnablesDeferredNotices(){assertThat(client.supports(8)).isTrue();}
 @Test void oldParentFallsBackWithoutSwitchingWireContract(){status=404;assertThat(client.supports(8)).isFalse();status=200;body="{\"channelId\":8,\"registrationNotices\":1}";assertThat(client.supports(8)).isFalse();}
 @Test void mismatchedChannelMalformedAndTrailingBodyFailClosed(){
  for(String value:new String[]{"{\"channelId\":9,\"registrationNotices\":2}","<html>nginx</html>","{\"channelId\":8,\"registrationNotices\":4294967298}","{\"channelId\":8,\"registrationNotices\":2} {}","{\"channelId\":8.5,\"registrationNotices\":2}"}){body=value;assertThat(client.supports(8)).isFalse();}
 }
}
