package com.minibank.ai.orchestrator.memory;

import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import com.minibank.ai.orchestrator.graph.*;
import com.minibank.ai.orchestrator.memory.MemoryStore.*;

/** Memory helps routing, account reads and recall. It has no access to transfer preparation or execution. */
@Service
public class AgentMemory {
    static final int MAX_FACTS = 50;
    // Measured with nomic-embed-text: the right note ranked first, but unrelated notes can score up to about 0.6.
    private static final double MIN_SIMILARITY = 0.52, MAX_GAP = 0.08;
    private static final Set<Intent> TOPICS = EnumSet.of(Intent.ACCOUNT, Intent.TRANSFER, Intent.LOAN, Intent.DEPOSIT, Intent.KNOWLEDGE);
    private static final Pattern SECRET = Pattern.compile("(?iuU)\\b(?:pass(?:word|wd|code|phrase)?|pin|cvv|cvc|otp|token|secret|şifrə\\w*|sifre\\w*|parol\\w*)\\b");

    private final MemoryStore store;
    private final MemoryEmbeddings embeddings;
    private final Interpreter interpreter;

    public AgentMemory(MemoryStore store, MemoryEmbeddings embeddings, Interpreter interpreter) {
        this.interpreter = interpreter;
        this.store = store;
        this.embeddings = embeddings;
    }

    public Options options(Owner owner) {
        return owner == null ? Options.NONE : store.options(owner);
    }

    public String recent(UUID session) {
        return store.recentMessages(session, 4).stream().map(m -> "- " + m.replaceAll("\\s+", " ").strip())
                .map(m -> m.length() > 200 ? m.substring(0, 200) : m).collect(Collectors.joining("\n"));
    }

    public AccountAgent.Context preferences(Owner owner) {
        return store.preferences(owner);
    }

    /** Re-reads the options, so switching memory off during a slow reply is respected. */
    public void record(Owner owner, BankingAgentState state) {
        if (owner == null || !state.error().isEmpty()) return;
        var options = store.options(owner);
        var answer = state.accountAnswer();
        if (options.longTerm() && answer != null && answer.status().equals("OK") && state.accountContext().accountId() != null)
            store.savePreferences(owner, state.accountContext().accountId(), state.accountContext().language());
        var topics = state.intents().stream().map(i -> i == Intent.TRANSFER_HISTORY ? Intent.TRANSFER : i).filter(TOPICS::contains).map(Enum::name).distinct().toList();
        if (options.episodic() && !topics.isEmpty()) store.recordEpisode(owner, state.identity().sessionId(), topics);
    }

    public Function<BankingAgentState, Map<String, Object>> bind(Owner owner, Options options) {
        return state -> {
            var results = new ArrayList<>(state.toolResults());
            results.add(new BankingAgentState.ToolResult("MEMORY", "OK", answer(owner, options, state.identity().sessionId(), MemoryRequest.interpret(interpreter, state.userMessage()), state.azerbaijani())));
            return Map.of("toolResults", List.copyOf(results));
        };
    }

    String answer(Owner owner, Options options, UUID session, MemoryRequest request, boolean az) {
        return switch (request.kind()) {
            case SAVE -> options.semantic() ? save(owner, request.text(), az) : off(az);
            case REMINDER -> az ? "Haqqınızda məlumatları yadda saxlaya bilirəm, amma xatırlatma qura və ya sonra iş görə bilmirəm." : "I can save facts about you, but I can't set reminders or do things later.";
            case EPISODES -> options.episodic() ? episodes(owner, session, az) : off(az);
            case LIST -> options.semantic() ? list(owner, az) : off(az);
            case SEARCH -> options.semantic() ? search(owner, request.text(), az) : off(az);
        };
    }

    private static String off(boolean az) {
        return az ? "Bu yaddaş növü söndürülüb. Onu “Memory” bölməsində aktiv edə bilərsiniz." : "This type of memory is turned off. You can turn it on under Memory.";
    }

    private String save(Owner owner, String raw, boolean az) {
        String text = raw.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
        if (text.length() > 300) return az ? "Qeyd 300 simvoldan qısa olmalıdır." : "Notes can be up to 300 characters. Please shorten it.";
        if (SECRET.matcher(text).find() || !MessageRedactor.redact(text).equals(text))
            return az ? "Şifrə, PIN, kart və ya hesab nömrələrini yadda saxlamıram." : "I don't save passwords, PINs, card numbers or account numbers.";
        if (store.facts(owner).size() >= MAX_FACTS)
            return az ? "Yaddaş doludur. “Memory” bölməsində köhnə qeydləri silin." : "Memory is full. Delete some notes under Memory first.";
        var vector = embeddings.fact(text);
        store.addFact(owner, text, vector.map(MemoryEmbeddings::encode).orElse(null), vector.isPresent() ? embeddings.modelId() : null);
        return (az ? "Yadda saxladım: " : "I'll remember: ") + text;
    }

    private String list(Owner owner, boolean az) {
        var facts = store.facts(owner);
        if (facts.isEmpty()) return nothing(az);
        String more = facts.size() > 10 ? "\n" + (az ? "Qalanları “Memory” bölməsindədir." : "The rest are under Memory.") : "";
        return (az ? "Mənə dedikləriniz:" : "You told me:") + bullets(facts.stream().limit(10).map(Fact::text).toList()) + more;
    }

    private String search(Owner owner, String question, boolean az) {
        var facts = store.storedFacts(owner);
        if (facts.isEmpty()) return nothing(az);
        var query = embeddings.question(question);
        Map<String, Double> scores = new LinkedHashMap<>();
        for (var fact : facts) scores.put(fact.text(), query.isPresent() ? similarity(owner, fact, query.get()) : sharedWords(question, fact.text()));
        double best = Collections.max(scores.values()), minimum = query.isPresent() ? Math.max(MIN_SIMILARITY, best - MAX_GAP) : 1;
        var matches = scores.entrySet().stream().filter(e -> e.getValue() >= minimum).sorted(Map.Entry.<String, Double>comparingByValue().reversed()).limit(3).map(Map.Entry::getKey).toList();
        if (matches.isEmpty()) return nothing(az);
        return (az ? "Bu qeydlər uyğun ola bilər:" : "These notes may be related:") + bullets(matches);
    }

    private double similarity(Owner owner, StoredFact fact, float[] query) {
        if (fact.embedding() != null && embeddings.modelId().equals(fact.model())) return MemoryEmbeddings.similarity(MemoryEmbeddings.decode(fact.embedding()), query);
        // Saved while the model was unavailable, or with another model.
        var vector = embeddings.fact(fact.text());
        vector.ifPresent(v -> store.saveEmbedding(owner, fact.id(), MemoryEmbeddings.encode(v), embeddings.modelId()));
        return vector.map(v -> MemoryEmbeddings.similarity(v, query)).orElse(0.0);
    }

    private static double sharedWords(String question, String fact) {
        var words = new HashSet<>(words(question));
        words.retainAll(words(fact));
        return words.size();
    }

    private static List<String> words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")).filter(w -> w.length() > 3).toList();
    }

    private String episodes(Owner owner, UUID session, boolean az) {
        var episodes = store.episodes(owner, session, 3);
        if (episodes.isEmpty()) return az ? "Əvvəlki söhbətlər barədə qeyd yoxdur." : "I have no record of earlier conversations.";
        return (az ? "Əvvəlki söhbətlərin mövzuları:" : "Topics from earlier conversations:") + bullets(episodes.stream()
                .map(e -> e.updatedAt().atZone(ZoneOffset.UTC).toLocalDate() + ": " + e.topics().stream().map(t -> topic(t, az)).collect(Collectors.joining(", "))).toList());
    }

    private static String topic(String intent, boolean az) {
        return switch (intent) {
            case "ACCOUNT" -> az ? "hesablar" : "accounts";
            case "TRANSFER" -> az ? "köçürmələr" : "transfers";
            case "LOAN" -> az ? "kreditlər" : "loans";
            case "DEPOSIT" -> az ? "əmanətlər" : "deposits";
            default -> az ? "bank sənədləri" : "bank documents";
        };
    }

    private static String nothing(boolean az) {
        return az ? "Bu barədə qeydim yoxdur. “Yadda saxla ki, ...” yazaraq əlavə edə bilərsiniz." : "I don't have a note about that. Say \"Remember that ...\" to add one.";
    }

    private static String bullets(List<String> lines) {
        return lines.stream().map(line -> "\n• " + line).collect(Collectors.joining());
    }
}
