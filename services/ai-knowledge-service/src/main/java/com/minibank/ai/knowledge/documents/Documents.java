package com.minibank.ai.knowledge.documents;

import java.time.*;
import java.util.*;
import jakarta.validation.constraints.*;

public final class Documents {
    public enum Classification { PUBLIC, CUSTOMER, STAFF, RESTRICTED }
    public record Metadata(@NotBlank @Size(max=200) String title, @NotNull Classification classification,
                           @NotNull LocalDate effectiveDate, @Size(max=12) Set<@Pattern(regexp="[a-z][a-z0-9:-]{0,63}") String> requiredPermissions) {
        public Metadata { requiredPermissions=requiredPermissions==null?Set.of():Set.copyOf(requiredPermissions); }
    }
    public record Page(Integer number, String text) {}
    public record Chunk(int ordinal, Integer page, String section, String text, String checksum) {}
    public record Index(String model, int dimension, List<float[]> vectors) {}
    public record Document(UUID documentId, int version, String title, Classification classification, LocalDate effectiveDate,
                           Set<String> requiredPermissions, String checksum, String model, int dimension, int chunks, Instant createdAt) {}
    public record Query(@NotBlank @Size(max=2000) String text, @Min(1) @Max(20) int limit, boolean hybrid) {}
    public record Snippet(UUID documentId, int version, String title, Integer page, String section, Classification classification,
                          LocalDate effectiveDate, String checksum, String text, double similarity, double keywordScore, double rankScore) {}
    private Documents() {}
}
