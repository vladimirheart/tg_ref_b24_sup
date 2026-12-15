package com.example.supportbot.service;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.example.supportbot.config.IntegrationRabbitProperties;
import com.example.supportbot.entity.Channel;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
class RegistrationNoticePublisherTest {
 @Test void explicitSnapshotSharesTheCanonicalCreationOutboxAndV1RemainsUnchanged()throws Exception{
  var outbox=mock(IntegrationTransportOutboxService.class);when(outbox.enqueueConversationTicketCreated(any(),any())).thenReturn(true);
  var publisher=new ConversationTicketCreatedPublisher(outbox,new IntegrationRabbitProperties());
  var c=new Channel();c.setId(8L);c.setPlatform("telegram");
  var cmd=new ConversationTicketCreationCommand(55L,"55","guest","Guest",Map.of(),List.of(),List.of(),c,OffsetDateTime.now());
  var notice=new RegistrationNotice("Новая заявка (номер ожидается)\nbody",null,"-100", "a".repeat(64),OffsetDateTime.now());
  publisher.publish(cmd,"raw",null,null,null,null,null);publisher.publish(cmd.withRegistrationNotice(notice),"raw2",null,null,null,null,null);
  var values=org.mockito.ArgumentCaptor.forClass(ConversationTicketCreatedEvent.class);verify(outbox,times(2)).enqueueConversationTicketCreated(values.capture(),any());
  assertThat(values.getAllValues().get(0).receiptDelivery()).isEqualTo("PARENT_V1");assertThat(values.getAllValues().get(0).registrationNotice()).isNull();
  assertThat(values.getAllValues().get(1).receiptDelivery()).isEqualTo("PARENT_V2");assertThat(values.getAllValues().get(1).registrationNotice()).isSameAs(notice);
  assertThat(values.getAllValues().get(1).userId()).isEqualTo(55);assertThat(values.getAllValues().get(1).channelId()).isEqualTo(8);
 }
}
