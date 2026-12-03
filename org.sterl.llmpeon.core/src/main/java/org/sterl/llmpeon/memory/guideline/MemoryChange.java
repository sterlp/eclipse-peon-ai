package org.sterl.llmpeon.memory.guideline;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.sterl.llmpeon.shared.WorkspaceGuideline;

/**
 * Immutable ordered batch of memory operations. Apply to a fresh list within
 * the adapter's atomicity boundary; write only the result. Target operations
 * (replace, remove, reset) carry the expected content revision that was shown to
 * the agent; add carries none.
 */
public final class MemoryChange {

    /** Maximum number of entries; enforced by both preview and replay. */
    static final int MAX_ENTRIES = 200;

    private final List<Op> operations;

    private MemoryChange(List<Op> operations) {
        this.operations = List.copyOf(operations);
    }

    // ---- factory methods (package-private; MemoryTool constructs these) ----

    static MemoryChange add(String text, String createdAt) {
        return new MemoryChange(List.of(new Add(text, createdAt)));
    }

    static MemoryChange replace(int index, String text, String targetRevision) {
        return new MemoryChange(List.of(new Replace(index, text, targetRevision)));
    }

    static MemoryChange remove(int index, String targetRevision) {
        return new MemoryChange(List.of(new Remove(index, targetRevision)));
    }

    static MemoryChange reset(String targetRevision) {
        return new MemoryChange(List.of(new Reset(targetRevision)));
    }

    static MemoryChange merge(List<MemoryChange> changes) {
        var all = new ArrayList<Op>();
        for (var c : changes) all.addAll(c.operations);
        return new MemoryChange(all);
    }

    // ---- revision (SHA-256 over ordered list + both fields, length-encoded) ----

    static String revisionOf(List<WorkspaceGuideline> entries) {
        var md = sha256();
        md.update(longBytes(entries.size()));
        for (var e : entries) {
            encode(md, e.text());
            encode(md, e.createdAt());
        }
        return hex(md.digest());
    }

    // ---- apply ----

    public Result applyTo(List<WorkspaceGuideline> current) {
        var entries = new ArrayList<>(current);
        var rejections = new ArrayList<String>();
        var currentRev = revisionOf(entries);

        for (var op : operations) {
            switch (op) {
                case Add a -> {
                    if (entries.size() >= MAX_ENTRIES) {
                        rejections.add("Cannot add: " + MAX_ENTRIES + " entry limit reached. Merge or replace an existing entry.");
                        continue;
                    }
                    entries.add(new WorkspaceGuideline(a.text, a.createdAt));
                    currentRev = revisionOf(entries);
                }
                case Replace r -> {
                    if (r.targetRevision != null && !r.targetRevision.equals(currentRev)) {
                        rejections.add("Cannot replace entry " + r.index + ": the memory has changed since shown. "
                                + "Read the current state and try again.");
                        continue;
                    }
                    if (r.index < 1 || r.index > entries.size()) {
                        rejections.add("Cannot replace entry " + r.index + ": index out of range (1–" + entries.size() + ").");
                        continue;
                    }
                    int ri = r.index - 1;
                    var old = entries.get(ri);
                    if (old.text().equals(r.text)) continue; // no-op
                    entries.set(ri, new WorkspaceGuideline(r.text, old.createdAt()));
                    currentRev = revisionOf(entries);
                }
                case Remove rem -> {
                    if (rem.targetRevision != null && !rem.targetRevision.equals(currentRev)) {
                        rejections.add("Cannot remove entry " + rem.index + ": the memory has changed since shown. "
                                + "Read the current state and try again.");
                        continue;
                    }
                    if (rem.index < 1 || rem.index > entries.size()) {
                        rejections.add("Cannot remove entry " + rem.index + ": index out of range (1–" + entries.size() + ").");
                        continue;
                    }
                    entries.remove(rem.index - 1);
                    currentRev = revisionOf(entries);
                }
                case Reset rst -> {
                    if (rst.targetRevision != null && !rst.targetRevision.equals(currentRev)) {
                        rejections.add("Cannot reset: the memory has changed since shown. "
                                + "Read the current state and try again.");
                        continue;
                    }
                    if (entries.isEmpty()) continue; // no-op
                    entries.clear();
                    currentRev = revisionOf(entries);
                }
            }
        }
        return new Result(Collections.unmodifiableList(entries), Collections.unmodifiableList(rejections));
    }

    // ---- model ----

    public record Result(List<WorkspaceGuideline> entries, List<String> rejections) {}

    // ---- internal op types ----

    sealed interface Op {}

    record Add(String text, String createdAt) implements Op {
        Add { Objects.requireNonNull(text); Objects.requireNonNull(createdAt); }
    }

    record Replace(int index, String text, String targetRevision) implements Op {
        Replace {
            Objects.requireNonNull(text);
            if (index < 1) throw new IllegalArgumentException("index must be >= 1");
        }
    }

    record Remove(int index, String targetRevision) implements Op {
        Remove {
            if (index < 1) throw new IllegalArgumentException("index must be >= 1");
        }
    }

    record Reset(String targetRevision) implements Op {}

    // ---- hash helpers ----

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }

    private static void encode(MessageDigest md, String s) {
        var bytes = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        md.update(longBytes(bytes.length));
        md.update(bytes);
    }

    private static byte[] longBytes(long v) {
        var b = new byte[8];
        for (int i = 7; i >= 0; i--) { b[i] = (byte) (v & 0xff); v >>>= 8; }
        return b;
    }

    private static String hex(byte[] bytes) {
        var sb = new StringBuilder(bytes.length * 2);
        for (var b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
