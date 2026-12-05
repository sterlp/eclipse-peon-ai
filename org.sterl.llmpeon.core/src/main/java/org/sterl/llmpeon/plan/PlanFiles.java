package org.sterl.llmpeon.plan;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import org.sterl.llmpeon.shared.ArchiveName;
import org.sterl.llmpeon.shared.FileUtils;

public final class PlanFiles {
    public static final String PLAN_DIR = "peon-plan";
    public static final String ACTIVE_PLAN = PLAN_DIR + "/active-plan.md";
    public static final String ARCHIVE_DIR = PLAN_DIR + "/archive";
    public static final String NO_PROJECT = "No project selected — ask the user to select a project.";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HH-mm");

    public enum Kind {
        DONE("done"), PARKED("parked");
        private final String suffix;
        Kind(String suffix) { this.suffix = suffix; }
    }

    private final Supplier<Path> projectRoot;
    private final Clock clock;
    private final PlanListener listener;

    public PlanFiles(Supplier<Path> projectRoot, Clock clock, PlanListener listener) {
        this.projectRoot = Objects.requireNonNull(projectRoot);
        this.clock = Objects.requireNonNull(clock);
        this.listener = Objects.requireNonNull(listener);
    }

    private Path root() {
        var root = projectRoot.get();
        if (root == null) throw new IllegalArgumentException(NO_PROJECT);
        return root;
    }

    public Optional<String> active() {
        var file = root().resolve(ACTIVE_PLAN);
        try {
            return Optional.of(Files.readString(file));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    public String save(String content) {
        var file = root().resolve(ACTIVE_PLAN);
        if (content == null || content.isBlank()) throw new IllegalArgumentException("Plan content must not be blank.");
        write(file, content);
        listener.saved();
        return ACTIVE_PLAN;
    }

    public String update(String oldString, String newString) {
        var file = root().resolve(ACTIVE_PLAN);
        var content = active().orElseThrow(() -> new IllegalArgumentException("No active plan exists."));
        var edit = FileUtils.applyEdit(ACTIVE_PLAN, content, oldString, newString == null ? "" : newString);
        write(file, edit.content());
        listener.saved();
        return ACTIVE_PLAN;
    }

    private void write(Path file, String content) {
        try {
            Files.createDirectories(file.getParent());
            var temp = Files.createTempFile(file.getParent(), "active-plan-", ".tmp");
            try {
                Files.writeString(temp, content);
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + file, e);
        }
    }

    public Optional<String> archive(Kind kind) {
        var root = root();
        var file = root.resolve(ACTIVE_PLAN);
        if (active().isEmpty()) return Optional.empty();
        var dir = root.resolve(ARCHIVE_DIR);
        var stem = STAMP.format(LocalDateTime.now(clock)) + "-" + kind.suffix;
        var name = ArchiveName.firstFreeName(stem, candidate -> Files.exists(dir.resolve(candidate)));
        try {
            Files.createDirectories(dir);
            Files.move(file, dir.resolve(name));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot archive " + file + " to " + dir.resolve(name), e);
        }
        listener.archived();
        return Optional.of(ARCHIVE_DIR + "/" + name);
    }

    public List<String> parked() {
        var dir = root().resolve(ARCHIVE_DIR);
        try (var files = Files.list(dir)) {
            return files.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.matches(".*-parked(?:-[0-9]+)?\\.md"))
                    .sorted(Comparator.comparing(name -> name.substring(0, name.length() - 3)))
                    .map(name -> ARCHIVE_DIR + "/" + name)
                    .toList();
        } catch (NoSuchFileException e) {
            return List.of();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list " + dir, e);
        }
    }
}
