package com.minibank.foundation;

import java.time.Instant;
import java.util.*;

/** Public event contract. Payloads must contain only explicitly approved synthetic identifiers. */
public record DomainEventEnvelope(UUID eventId,String eventType,int schemaVersion,UUID aggregateId,
                                  Instant occurredAt,String correlationId,Map<String,Object> payload) {
 public DomainEventEnvelope {
  Objects.requireNonNull(eventId);Objects.requireNonNull(aggregateId);Objects.requireNonNull(occurredAt);
  if(eventType==null||eventType.isBlank()||schemaVersion!=1)throw new IllegalArgumentException("Invalid event contract");
  if(correlationId==null||!correlationId.matches("[A-Za-z0-9._:-]{1,128}"))correlationId=eventId.toString();
  payload=Map.copyOf(payload);
 }
}
