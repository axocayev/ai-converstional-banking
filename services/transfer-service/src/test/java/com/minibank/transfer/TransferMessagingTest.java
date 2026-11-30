package com.minibank.transfer;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class TransferMessagingTest {
    @Test void publishesPersistentJsonWithStableMessageIdAndRequiresAck() throws Exception {
        var rabbit=mock(RabbitTemplate.class); UUID id=UUID.randomUUID();
        doAnswer(call -> {
            Message message=call.getArgument(2); var props=message.getMessageProperties();
            assertEquals(id.toString(),props.getMessageId()); assertEquals("application/json",props.getContentType());
            assertEquals(MessageDeliveryMode.PERSISTENT,props.getDeliveryMode()); assertEquals("request-123",props.getCorrelationId());
            ((CorrelationData)call.getArgument(3)).getFuture().complete(new CorrelationData.Confirm(true,null)); return null;
        }).when(rabbit).send(eq("minibank.transfers"),eq("transfer.completed"),any(Message.class),any(CorrelationData.class));
        new TransferMessagingConfiguration().transferEventSender(rabbit,100).send(id,"TransferCompleted","transfer.completed","{}","request-123");
        verify(rabbit).setMandatory(true);
    }
    @Test void nackOrUnroutableMessageDoesNotCountAsDelivery() {
        for(boolean returned:new boolean[]{false,true}) {
            var rabbit=mock(RabbitTemplate.class);
            doAnswer(call -> {
                CorrelationData data=call.getArgument(3);
                if(returned) data.setReturned(new ReturnedMessage(call.getArgument(2),312,"NO_ROUTE","minibank.transfers","transfer.completed"));
                data.getFuture().complete(new CorrelationData.Confirm(returned,null)); return null;
            }).when(rabbit).send(anyString(),anyString(),any(Message.class),any(CorrelationData.class));
            var sender=new TransferMessagingConfiguration().transferEventSender(rabbit,100);
            assertThrows(IllegalStateException.class,() -> sender.send(UUID.randomUUID(),"TransferCompleted","transfer.completed","{}",null));
        }
    }
    @Test void absentConfirmationTimesOutInsteadOfAcknowledgingOutbox() {
        var sender=new TransferMessagingConfiguration().transferEventSender(mock(RabbitTemplate.class),1);
        assertThrows(java.util.concurrent.TimeoutException.class,() -> sender.send(UUID.randomUUID(),"TransferCompleted","transfer.completed","{}",null));
    }
}
