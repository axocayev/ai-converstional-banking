package com.minibank.card;

import com.minibank.foundation.DomainEventEnvelope;
import java.util.Set;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Configuration
@ConditionalOnProperty(name="minibank.cards.rabbit-enabled",havingValue="true",matchIfMissing=true)
public class DemoNotificationConsumer {
 private final JdbcTemplate jdbc;private final ObjectMapper mapper;
 private static final Set<String> TYPES=Set.of("CardOrdered","CardIssued","TransferCompleted","LoanApproved","LoanDisbursed","DepositOpened");
 public DemoNotificationConsumer(JdbcTemplate jdbc,ObjectMapper mapper){this.jdbc=jdbc;this.mapper=mapper;}
 @Bean Declarables notificationTopology(){
  var exchange=new TopicExchange("minibank.domain.events",true,false);
  var dead=new TopicExchange("minibank.domain.events.dead",true,false);
  var queue=QueueBuilder.durable("minibank.demo.notifications").deadLetterExchange(dead.getName()).deadLetterRoutingKey("notification.failed").build();
  var dlq=QueueBuilder.durable("minibank.demo.notifications.dlq").build();
  return new Declarables(exchange,dead,queue,dlq,BindingBuilder.bind(queue).to(exchange).with("#"),BindingBuilder.bind(dlq).to(dead).with("notification.failed"));
 }
 @RabbitListener(queues="minibank.demo.notifications")
 @Transactional
 public void consume(Message message){
  var event=mapper.readValue(message.getBody(),DomainEventEnvelope.class);
  if(!TYPES.contains(event.eventType()))throw new IllegalArgumentException("Unsupported event type");
  if(!jdbc.queryForList("select event_id from notification_inbox where event_id=?",event.eventId()).isEmpty())return;
  jdbc.update("insert into notification_inbox(event_id,event_type,correlation_id,received_at) values(?,?,?,CURRENT_TIMESTAMP)",event.eventId(),event.eventType(),event.correlationId());
  org.slf4j.LoggerFactory.getLogger(getClass()).atInfo().addKeyValue("eventId",event.eventId()).addKeyValue("eventType",event.eventType()).addKeyValue("correlationId",event.correlationId()).log("Demo notification recorded");
 }
}
