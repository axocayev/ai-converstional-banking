package com.minibank.deposit;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
@Configuration @ConditionalOnProperty(name="minibank.deposits.events-enabled",havingValue="true",matchIfMissing=true)
public class DepositOutbox {
 @Bean TopicExchange depositExchange(){return new TopicExchange("minibank.domain.events",true,false);}
 @Bean Queue depositEventQueue(){return new Queue("minibank.deposits.events",true);}
 @Bean Binding depositBinding(Queue depositEventQueue,TopicExchange depositExchange){return BindingBuilder.bind(depositEventQueue).to(depositExchange).with("deposit.#");}
 @Bean Publisher depositPublisher(JdbcTemplate jdbc,PlatformTransactionManager manager,RabbitTemplate rabbit){rabbit.setMandatory(true);return new Publisher(jdbc,new TransactionTemplate(manager),rabbit);}
 static class Publisher {
  private final JdbcTemplate jdbc;private final TransactionTemplate tx;private final RabbitTemplate rabbit;
  Publisher(JdbcTemplate jdbc,TransactionTemplate tx,RabbitTemplate rabbit){this.jdbc=jdbc;this.tx=tx;this.rabbit=rabbit;}
  @Scheduled(fixedDelayString="${minibank.deposits.outbox-delay-ms:2000}",initialDelayString="${minibank.deposits.outbox-delay-ms:2000}") public void publish(){for(int i=0;i<20;i++)if(!one())break;}
  boolean one(){return Boolean.TRUE.equals(tx.execute(s->{
   var rows=jdbc.queryForList("select * from deposit_outbox where published_at is null and next_attempt_at<=? order by created_at,id limit 1 for update skip locked",Timestamp.from(Instant.now()));if(rows.isEmpty())return false;
   var row=rows.getFirst();UUID id=(UUID)row.get("id");
   try {
    var props=new MessageProperties();props.setContentType("application/json");props.setContentEncoding("UTF-8");props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);props.setMessageId(id.toString());props.setType("DepositOpened");
    var mapper=new tools.jackson.databind.ObjectMapper();
    var source=mapper.readTree((String)row.get("payload"));
    var envelope=new com.minibank.foundation.DomainEventEnvelope(id,"DepositOpened",1,UUID.fromString(source.get("applicationId").asText()),((Timestamp)row.get("created_at")).toInstant(),id.toString(),java.util.Map.of("currency","AZN"));
    props.setCorrelationId(envelope.correlationId());props.setHeader("X-Correlation-ID",envelope.correlationId());
    var confirm=new CorrelationData(id.toString());rabbit.send("minibank.domain.events","deposit.opened",new Message(mapper.writeValueAsString(envelope).getBytes(StandardCharsets.UTF_8),props),confirm);
    var result=confirm.getFuture().get(5,TimeUnit.SECONDS);if(!result.ack()||confirm.getReturned()!=null)throw new IllegalStateException("Unconfirmed deposit event");
    jdbc.update("update deposit_outbox set published_at=?,attempts=attempts+1 where id=?",Timestamp.from(Instant.now()),id);
   }catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();int attempts=((Number)row.get("attempts")).intValue()+1;long delay=Math.min(300,1L<<Math.min(attempts,8));jdbc.update("update deposit_outbox set attempts=?,next_attempt_at=? where id=?",attempts,Timestamp.from(Instant.now().plusSeconds(delay)),id);}
   return true;
  }));}
 }
}
