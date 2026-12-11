package org.sterl.llmpeon.tool;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;
import org.sterl.llmpeon.exception.ExceptionUtil;
import org.sterl.llmpeon.shared.FileUtils;
import org.sterl.llmpeon.shared.GrepHit;
import org.sterl.llmpeon.shared.OutputTrim;
import org.sterl.llmpeon.shared.SearchQuery;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.shared.TextFileTypes;

public class AiReponseBuilder {

    public static final int MAX_GREP_FILES = 100;
    public static final int MAX_GREP_LINES = 100;

    public static final int MAX_BUILD_MARKERS = 100;

    public static final int MAX_SUGGESTIONS = 3;

    public static final int REFERENCES_DEFAULT_LIMIT = 50;
    public static final int REFERENCES_MAX_LIMIT = 500;

    public record ReferenceHit(String path, @Nullable Integer line) {}

    public static int referenceLimit(@Nullable Integer requested) {
        return requested == null || requested <= 0 ? REFERENCES_DEFAULT_LIMIT
                : Math.min(requested, REFERENCES_MAX_LIMIT);
    }

    public static String references(List<ReferenceHit> shown, int total, @Nullable Integer requested) {
        var byPath = new java.util.LinkedHashMap<String, List<ReferenceHit>>();
        for (var hit : shown) byPath.computeIfAbsent(hit.path(), k -> new ArrayList<>()).add(hit);
        var result = new StringBuilder();
        for (var entry : byPath.entrySet()) {
            var lines = entry.getValue().stream().filter(h -> h.line() != null)
                    .map(h -> String.valueOf(h.line())).toList();
            if (!lines.isEmpty()) result.append(entry.getKey()).append(" @ lines: ")
                    .append(String.join(", ", lines)).append('\n');
            int missing = entry.getValue().size() - lines.size();
            if (missing > 0) result.append(entry.getKey()).append(" — ").append(missing)
                    .append(" references without source/line\n");
        }
        if (requested != null && requested > REFERENCES_MAX_LIMIT) {
            result.append("limit set to 500 (maximum; requested ").append(requested).append(")\n");
        }
        if (total > referenceLimit(requested)) {
            result.append("showing ").append(shown.size()).append(" of ").append(total)
                    .append(" references — raise limit (max 500) or narrow by projectName");
        }
        return result.toString();
    }

    /**
     * R-OD-5: renders build marker lines (all errors first, then warnings), capped at
     * {@code cap} lines total. {@code cap <= 0} means unlimited. The cap is disclosed only
     * when {@code total > cap} (exactly at the cap nothing was cropped): blank line +
     * "showing &lt;cap&gt; of &lt;total&gt; markers".
     */
    public static String buildMarkers(List<String> errors, List<String> warnings, int cap) {
        int total = errors.size() + warnings.size();
        int shown = cap > 0 ? Math.min(total, cap) : total;
        var result = new StringBuilder();
        int printed = 0;
        for (String line : errors) {
            if (printed >= shown) break;
            result.append(line).append(System.lineSeparator());
            printed++;
        }
        for (String line : warnings) {
            if (printed >= shown) break;
            result.append(line).append(System.lineSeparator());
            printed++;
        }
        if (cap > 0 && total > cap) {
            result.append(System.lineSeparator())
                  .append("showing " + cap + " of " + total + " markers");
        }
        return result.toString();
    }


    public static String searchComplete(List<String> results) {
        return searchComplete(results, null);
    }

    /**
     * R-OD: discloses a reached result cap ("capped at N — narrow your search") — a tool must
     * never lie about a limit. Trigger is {@code >=}: exactly at the limit the result is already
     * cropped. {@code limit <= 0} means unlimited → no disclosure.
     */
    public static String searchComplete(List<String> results, int limit, String suffix) {
        if (limit > 0 && results.size() >= limit) {
            suffix = suffix == null
                    ? "capped at " + limit + " — narrow your search"
                    : suffix + System.lineSeparator() + "capped at " + limit + " — narrow your search";
        }
        return searchComplete(results, suffix);
    }
    public static String grepComplete(List<String> results, String suffix) {
        var result = new StringBuilder();
        if (results.isEmpty()) {
            result.append("no matches");
        } else {
            results.forEach(s -> result.append(s).append(System.lineSeparator()));
        }
        if (suffix != null) result.append(System.lineSeparator()).append(suffix);
        return result.toString();
    }

    /**
     * R8: renders grep hits as {@code file:line: text} (1-based, unpadded), replacing the old
     * per-file occurrence counts. Caps: {@code maxFiles} distinct files, {@code maxLines} lines
     * total (cross-file); the rendered body then goes through {@link OutputTrim} — per-line cap
     * {@link OutputTrim#MAX_LINE_CHARS} on the FULL rendered line plus the
     * {@link OutputTrim#DEFAULT_MAX_CHARS} head/tail window. Honesty stays in the output: mode
     * hint (R2c), type-filter hint (R6a/R6b), the line-cap disclosure and the truncated-line
     * disclosure.
     */
    public static String grepComplete(List<GrepHit> hits, SearchQuery query, int maxFiles, int maxLines,
            String extension) {
        int total = hits.size();
        int shown = Math.min(total, maxLines);
        var lines = new ArrayList<String>(shown);
        for (int i = 0; i < shown; i++) {
            var h = hits.get(i);
            lines.add(h.file() + ":" + h.line() + ": " + h.text());
        }
        var trim = OutputTrim.trim(lines, OutputTrim.DEFAULT_MAX_CHARS);

        String suffix = query.modeHint();
        if (total > maxLines) {
            suffix = "showing " + shown + " of " + total + " matched lines — narrow your search"
                    + System.lineSeparator() + suffix;
        }
        if (total == 0 && !StringUtil.hasValue(extension)) {
            suffix += System.lineSeparator() + TextFileTypes.filterHint();
        }
        if (GrepHit.fileCount(hits) >= maxFiles) {
            suffix += System.lineSeparator()
                    + "... result capped at " + maxFiles + " files. Narrow your search path.";
        }
        if (trim.truncatedLines() > 0) {
            suffix += System.lineSeparator()
                    + trim.truncatedLines() + " line(s) truncated at " + OutputTrim.MAX_LINE_CHARS + " chars";
        }
        return grepComplete(lines.isEmpty() ? List.of() : List.of(trim.text()), suffix);
    }

    public static String searchComplete(List<String> results, String suffix) {
        var result = new StringBuilder();
        if (results.isEmpty()) {
            result.append("No files found.").append("\n")
                  .append("1. Retry with a different, shorter or more generic term (max 3 attempts total).").append(System.lineSeparator())
                  .append("2. After all attempts failed: if the result is critical, ask the user - otherwise continue.");
        } else {
            results.forEach(s -> result.append(s).append(System.lineSeparator()));
        }
        if (suffix != null) result.append(System.lineSeparator()).append(suffix);
        return result.toString();
    }

    public static String didYouMean(List<String> matches, String searchTool) {
        if (matches.isEmpty()) return "";
        var sb = new StringBuilder();
        sb.append(System.lineSeparator()).append("Did you mean:");
        int shown = Math.min(matches.size(), MAX_SUGGESTIONS);
        for (int i = 0; i < shown; i++) {
            sb.append(System.lineSeparator()).append(matches.get(i));
        }
        if (matches.size() > MAX_SUGGESTIONS) {
            sb.append(System.lineSeparator()).append("more matches — use ").append(searchTool);
        }
        return sb.toString();
    }

    public static String didYouMeanFailure(String message) {
        return System.lineSeparator() + "Did you mean: suggestion search failed: " + message;
    }

    public record ReadMissSuggestion(String appendix, @Nullable RuntimeException searchFailure) {}

    public static ReadMissSuggestion readMissSuggestion(
            String filePath, String searchTool,
            BiFunction<String, Integer, List<String>> search,
            @Nullable Predicate<RuntimeException> additionalCancellation) {
        var normalized = FileUtils.normalizePath(filePath);
        var segment = normalized.substring(normalized.lastIndexOf('/') + 1);
        if (segment.isBlank()) {
            return new ReadMissSuggestion("", null);
        }
        List<String> matches;
        try {
            matches = search.apply(segment, MAX_SUGGESTIONS + 1);
        } catch (RuntimeException e) {
            if (ExceptionUtil.isCanceled(e)
                    || (additionalCancellation != null && additionalCancellation.test(e))) {
                throw e;
            }
            return new ReadMissSuggestion(didYouMeanFailure(e.getMessage()), e);
        }
        return new ReadMissSuggestion(didYouMean(matches, searchTool), null);
    }
}