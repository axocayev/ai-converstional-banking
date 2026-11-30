package com.minibank.foundation;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DomainEventEnvelopeTest {
 @Test void correlationFallsBackToStableEventIdentity(){UUID id=UUID.randomUUID();var event=new DomainEventEnvelope(id,"CardOrdered",1,UUID.randomUUID(),Instant.now(),null,Map.of());assertEquals(id.toString(),event.correlationId());}
 @Test void unsupportedSchemaIsRejected(){assertThrows(IllegalArgumentException.class,()->new DomainEventEnvelope(UUID.randomUUID(),"CardOrdered",2,UUID.randomUUID(),Instant.now(),"test",Map.of()));}
}
