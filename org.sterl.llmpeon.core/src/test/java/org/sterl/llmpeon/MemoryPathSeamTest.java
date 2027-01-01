package org.sterl.llmpeon;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.ProviderMismatchException;

import org.junit.jupiter.api.Test;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;

/**
 * The seam limit stated in org.sterl.llmpeon.core/docs/architecture.md
 * ("Testbarkeit — Nähte für echte Abhängigkeiten"), measured rather than asserted in prose: a
 * substitute file system reaches exactly as far as the type {@code Path} is carried. A tool taking the
 * path as text parses it onto the default provider again, and the resolve across both providers fails —
 * so a {@code Path.of(String)} in a signature is a seam that cannot be closed from the test side.
 * <p>
 * The file system belongs to this test and is closed with it; there is no global
 * {@code @TempDir} default, so no other class is affected.
 */
class MemoryPathSeamTest {

    @Test
    void aMemoryPathNeverAcceptsAPathOfTheDefaultProvider() throws Exception {
        try (FileSystem memory = Jimfs.newFileSystem(Configuration.unix())) {
            Path base = Files.createTempDirectory(memory.getPath("/"), "junit-");

            assertThatExceptionOfType(ProviderMismatchException.class)
                    .isThrownBy(() -> base.resolve(Path.of("sub/dir.txt")));
        }
    }
}
