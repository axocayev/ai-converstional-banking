package com.minibank.loan;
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
@Configuration @ConditionalOnProperty(name="minibank.loans.events-enabled",havingValue="true",matchIfMissing=true)
public class LoanOutbox {
 @Bean TopicExchange loanExchange(){return new TopicExchange("minibank.domain.events",true,false);}
 @Bean Queue loanEventQueue(){return new Queue("minibank.loans.events",true);}
 @Bean Binding loanBinding(Queue loanEventQueue,TopicExchange loanExchange){return BindingBuilder.bind(loanEventQueue).to(loanExchange).with("loan.#");}
 @Bean Publisher loanPublisher(JdbcTemplate jdbc,PlatformTransactionManager manager,RabbitTemplate rabbit){rabbit.setMandatory(true);return new Publisher(jdbc,new TransactionTemplate(manager),rabbit);}
 static class Publisher {
  private final JdbcTemplate jdbc;private final TransactionTemplate tx;private final RabbitTemplate rabbit;
  Publisher(JdbcTemplate jdbc,TransactionTemplate tx,RabbitTemplate rabbit){this.jdbc=jdbc;this.tx=tx;this.rabbit=rabbit;}
  @Scheduled(fixedDelayString="${minibank.loans.outbox-delay-ms:2000}",initialDelayString="${minibank.loans.outbox-delay-ms:2000}") public void publish(){for(int i=0;i<20;i++)if(!one())break;}
  boolean one(){return Boolean.TRUE.equals(tx.execute(s->{
   var rows=jdbc.queryForList("select * from loan_outbox where published_at is null and next_attempt_at<=? order by created_at,id limit 1 for update skip locked",Timestamp.from(Instant.now()));if(rows.isEmpty())return false;
   var row=rows.getFirst();UUID id=(UUID)row.get("id");
   try {
    var props=new MessageProperties();props.setContentType("application/json");props.setContentEncoding("UTF-8");props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);props.setMessageId(id.toString());props.setType("DepositOpened");
    var mapper=new tools.jackson.databind.ObjectMapper();
    var envelope=mapper.readValue((String)row.get("payload"),com.minibank.foundation.DomainEventEnvelope.class);
    props.setType(envelope.eventType());
    props.setCorrelationId(envelope.correlationId());props.setHeader("X-Correlation-ID",envelope.correlationId());
    var confirm=new CorrelationData(id.toString());rabbit.send("minibank.domain.events","loan.event",new Message(mapper.writeValueAsString(envelope).getBytes(StandardCharsets.UTF_8),props),confirm);
    var result=confirm.getFuture().get(5,TimeUnit.SECONDS);if(!result.ack()||confirm.getReturned()!=null)throw new IllegalStateException("Unconfirmed deposit event");
    jdbc.update("update loan_outbox set published_at=?,attempts=attempts+1 where id=?",Timestamp.from(Instant.now()),id);
   }catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();int attempts=((Number)row.get("attempts")).intValue()+1;long delay=Math.min(300,1L<<Math.min(attempts,8));jdbc.update("update loan_outbox set attempts=?,next_attempt_at=? where id=?",attempts,Timestamp.from(Instant.now().plusSeconds(delay)),id);}
   return true;
  }));}
 }
}
