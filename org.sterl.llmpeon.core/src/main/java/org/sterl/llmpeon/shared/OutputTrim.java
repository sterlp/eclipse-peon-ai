package org.sterl.llmpeon.shared;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Character trimming for guardrails and a head/tail memory window for Shell capture.
 *
 * <p>Head/tail split: head gets {@code maxChars/3}, tail the remaining 2/3 (end first — errors
 * sit at the end of build logs). The body is assembled with literal {@code "\n"} separators
 * (platform-independent, deterministic — Trim/Tail reassembly decision 2026-09-29); the caller's
 * own framing (cwd/exit/filter lines) keeps {@code System.lineSeparator()}.
 *
 * <p>Thread-safety: a {@link Window} is one instance per call, written by a single reader
 * thread; {@link Window#build()} runs after {@code join()} (happens-before), so no internal
 * synchronization is needed. {@link #trim(List, int)} is a pure function.
 */
public final class OutputTrim {

    private OutputTrim() {}

    public static String trimText(String text, int maxChars) {
        if (maxChars <= 0) throw new IllegalArgumentException("maxChars must be positive");
        if (text.length() <= maxChars) return text;
        var marker = "\n…\n";
        if (maxChars <= marker.length()) return text.substring(0, maxChars);
        int available = maxChars - marker.length();
        int head = available / 3;
        int tail = available - head;
        return text.substring(0, head) + marker + text.substring(text.length() - tail);
    }

    /**
     * One-shot trim over an existing line list (Grep). Equivalent to
     * {@code window + addLine* + build}.
     */
    public static Result trim(List<String> lines, int maxChars) {
        Window window = window(maxChars);
        for (String line : lines) window.addLine(line);
        return window.build();
    }

    /**
     * Streaming window for a line source (Shell reader). One instance per call:
     * {@code addLine} from the reader thread, {@code build()} after {@code join()}.
     * A non-positive {@code maxChars} falls back to 10,000 characters.
     */
    public static Window window(int maxChars) {
        return new Window(maxChars > 0 ? maxChars : 10_000);
    }


    /**
     * Head/tail char window. Head keeps whole lines while the 1/3 budget allows (the first line
     * always, even alone over budget); tail is a ring over the 2/3 budget that evicts the oldest
     * line first and always keeps the newest.
     */
    public static final class Window {
        private final List<String> head = new ArrayList<>();
        private final Deque<String> tail = new ArrayDeque<>();
        private final int headBudget;
        private final int tailBudget;
        private int headCost;
        private int tailCost;
        private int droppedLines;
        private int totalLines;
        private long totalChars;
        private boolean headClosed;

        private Window(int maxChars) {
            this.headBudget = maxChars / 3;
            this.tailBudget = maxChars - headBudget;
        }

        /**
         * Feed one raw line into head or the tail ring. Writer: the single reader thread.
         */
        public void addLine(String line) {
            if (line == null) line = "";
            totalLines++;
            totalChars += line.length() + 1L;
            int cost = line.length() + 1;
            if (head.isEmpty() && !headClosed) {
                head.add(line);
                headCost += cost;
                if (headCost > headBudget) headClosed = true;
            } else if (!headClosed && headCost + cost <= headBudget) {
                head.add(line);
                headCost += cost;
            } else {
                headClosed = true;
                tail.addLast(line);
                tailCost += cost;
                while (tailCost > tailBudget && tail.size() > 1) {
                    String evicted = tail.pollFirst();
                    tailCost -= evicted.length() + 1;
                    droppedLines++;
                }
            }
        }

        /** No lines fed yet (Shell timeout-without-output branch). */
        public boolean isEmpty() {
            return totalLines == 0;
        }

        /**
         * Assembles the trimmed result — call after the reader thread has joined.
         * Dropped middle lines are marked by an ellipsis between head and tail.
         */
        public Result build() {
            if (totalLines == 0) return new Result("", 0, 0, 0, 0, false);
            int shownLines = head.size() + tail.size();
            int shownChars = headCost + tailCost - 1;
            boolean truncated = droppedLines > 0;
            String text = truncated
                    ? String.join("\n", head) + "\n…\n" + String.join("\n", tail)
                    : joinAll();
            return new Result(text, shownLines, totalLines, totalChars, shownChars, truncated);
        }

        private String joinAll() {
            List<String> all = new ArrayList<>(head);
            all.addAll(tail);
            return String.join("\n", all);
        }

    }

    /**
     * Trim result.
     * <ul>
     *   <li>{@code text}: body, {@code "\n"}-joined, with an ellipsis for dropped middle lines.</li>
     *   <li>{@code totalChars}: Σ raw line+1 over all fed lines (including line separators) — with a Shell
     *       filter that is the raw chars of the matched lines; the filter's own disclosure
     *       names the total line count separately.</li>
     *   <li>{@code shownChars}: head+tail chars incl. separators, excl. the note.</li>
     * </ul>
     */
    public record Result(String text, int shownLines, int totalLines,
                         long totalChars, int shownChars, boolean truncated) {}
}
