package com.minibank.ai.orchestrator.memory;

import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import com.minibank.ai.orchestrator.graph.AccountAgent;

/** Every statement is scoped to the validated subject and canonical customer. */
@Repository
public class MemoryStore {
    public record Owner(String subject, UUID customerId) {
        public Owner {
            Objects.requireNonNull(subject);
            Objects.requireNonNull(customerId);
        }
    }
    public record Options(boolean shortTerm, boolean longTerm, boolean semantic, boolean episodic) {
        public static final Options NONE = new Options(false, false, false, false);
        static final Options DEFAULT = new Options(true, true, true, true);
    }
    public record Fact(UUID id, String text, Instant createdAt) {}
    public record Episode(UUID sessionId, List<String> topics, Instant updatedAt) {}
    record StoredFact(UUID id, String text, String embedding, String model) {}

    private final JdbcTemplate jdbc;

    public MemoryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Options options(Owner owner) {
        return jdbc.query("select short_term,long_term,semantic,episodic from ai_memory_profiles where authenticated_subject=? and customer_id=?",
                (r, n) -> new Options(r.getBoolean(1), r.getBoolean(2), r.getBoolean(3), r.getBoolean(4)), owner.subject(), owner.customerId())
                .stream().findFirst().orElse(Options.DEFAULT);
    }

    @Transactional
    public void saveOptions(Owner owner, Options options) {
        ensureProfile(owner);
        jdbc.update("update ai_memory_profiles set short_term=?,long_term=?,semantic=?,episodic=?,updated_at=CURRENT_TIMESTAMP where authenticated_subject=? and customer_id=?",
                options.shortTerm(), options.longTerm(), options.semantic(), options.episodic(), owner.subject(), owner.customerId());
    }

    private void ensureProfile(Owner owner) {
        jdbc.update("insert into ai_memory_profiles(authenticated_subject,customer_id) values(?,?) on conflict do nothing", owner.subject(), owner.customerId());
    }

    /** Short-term: customer messages only, so balances and document excerpts never return to the model. */
    public List<String> recentMessages(UUID session, int limit) {
        var rows = new ArrayList<>(jdbc.queryForList("select content from ai_chat_messages where session_id=? and role='USER' order by sequence desc limit ?", String.class, session, limit));
        Collections.reverse(rows);
        return rows;
    }

    /** Long-term: a starting point only. AccountAgent still checks the account against the owned inventory. */
    public AccountAgent.Context preferences(Owner owner) {
        return jdbc.query("select preferred_account_id,preferred_language from ai_memory_profiles where authenticated_subject=? and customer_id=?",
                (r, n) -> new AccountAgent.Context(r.getObject(1, UUID.class), "BALANCE", r.getString(2) == null ? "en" : r.getString(2)), owner.subject(), owner.customerId())
                .stream().findFirst().orElse(AccountAgent.Context.empty());
    }

    @Transactional
    public void savePreferences(Owner owner, UUID account, String language) {
        ensureProfile(owner);
        jdbc.update("update ai_memory_profiles set preferred_account_id=?,preferred_language=?,updated_at=CURRENT_TIMESTAMP where authenticated_subject=? and customer_id=?",
                account, language, owner.subject(), owner.customerId());
    }

    public List<Fact> facts(Owner owner) {
        return jdbc.query("select id,content,created_at from ai_memory_facts where authenticated_subject=? and customer_id=? order by created_at desc,id",
                (r, n) -> new Fact(r.getObject(1, UUID.class), r.getString(2), r.getTimestamp(3).toInstant()), owner.subject(), owner.customerId());
    }

    List<StoredFact> storedFacts(Owner owner) {
        return jdbc.query("select id,content,embedding,embedding_model from ai_memory_facts where authenticated_subject=? and customer_id=? order by created_at desc,id",
                (r, n) -> new StoredFact(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4)), owner.subject(), owner.customerId());
    }

    void addFact(Owner owner, String text, String embedding, String model) {
        jdbc.update("insert into ai_memory_facts(id,authenticated_subject,customer_id,content,embedding,embedding_model) values(?,?,?,?,?,?) on conflict do nothing",
                UUID.randomUUID(), owner.subject(), owner.customerId(), text, embedding, model);
    }

    void saveEmbedding(Owner owner, UUID fact, String embedding, String model) {
        jdbc.update("update ai_memory_facts set embedding=?,embedding_model=? where id=? and authenticated_subject=? and customer_id=?", embedding, model, fact, owner.subject(), owner.customerId());
    }

    public boolean deleteFact(Owner owner, UUID id) {
        return jdbc.update("delete from ai_memory_facts where id=? and authenticated_subject=? and customer_id=?", id, owner.subject(), owner.customerId()) == 1;
    }

    public List<Episode> episodes(Owner owner, UUID excludedSession, int limit) {
        return jdbc.query("select session_id,topics,updated_at from ai_memory_episodes where authenticated_subject=? and customer_id=? and session_id<>? order by updated_at desc,session_id limit ?",
                (r, n) -> new Episode(r.getObject(1, UUID.class), List.of(r.getString(2).split(",")), r.getTimestamp(3).toInstant()),
                owner.subject(), owner.customerId(), excludedSession == null ? new UUID(0, 0) : excludedSession, limit);
    }

    @Transactional
    public void recordEpisode(Owner owner, UUID session, Collection<String> topics) {
        var merged = new LinkedHashSet<String>();
        jdbc.queryForList("select topics from ai_memory_episodes where session_id=? and authenticated_subject=? and customer_id=?", String.class, session, owner.subject(), owner.customerId())
                .forEach(saved -> merged.addAll(List.of(saved.split(","))));
        merged.addAll(topics);
        String value = String.join(",", merged);
        jdbc.update("insert into ai_memory_episodes(session_id,authenticated_subject,customer_id,topics) values(?,?,?,?) on conflict do nothing", session, owner.subject(), owner.customerId(), value);
        jdbc.update("update ai_memory_episodes set topics=?,updated_at=CURRENT_TIMESTAMP where session_id=? and authenticated_subject=? and customer_id=?", value, session, owner.subject(), owner.customerId());
    }

    /** Removes everything remembered across conversations; the customer's on/off choices stay. */
    @Transactional
    public void clear(Owner owner) {
        jdbc.update("delete from ai_memory_facts where authenticated_subject=? and customer_id=?", owner.subject(), owner.customerId());
        jdbc.update("delete from ai_memory_episodes where authenticated_subject=? and customer_id=?", owner.subject(), owner.customerId());
        jdbc.update("update ai_memory_profiles set preferred_account_id=null,preferred_language=null,updated_at=CURRENT_TIMESTAMP where authenticated_subject=? and customer_id=?", owner.subject(), owner.customerId());
    }
}
