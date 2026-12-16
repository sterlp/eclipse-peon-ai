package org.sterl.llmpeon.shared;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

/**
 * The one place that validates and loads a picture (R-RP-2/3, org.sterl.llmpeon.core/docs/read-picture-tool.md).
 * Large decodable pictures are reduced in memory; the source file stays unchanged (R-RP-9).
 */
public final class PictureFile {

    public static final long MAX_BYTES = 4L * 1024 * 1024;
    public static final long SHRINK_ABOVE = 3L * 1024 * 1024;
    public static final long MAX_DECODE_BYTES = 20L * 1024 * 1024;
    private static final PictureShrink SHRINK = new PictureShrink(PictureShrink.MAX_PIXELS);

    private static final Map<String, String> MIME = Map.of(
            "png", "image/png",
            "jpg", "image/jpeg",
            "jpeg", "image/jpeg",
            "gif", "image/gif",
            "webp", "image/webp");

    private static final String SUPPORTED = "png, jpg, jpeg, gif, webp";

    private PictureFile() {}

    /**
     * Extension → decode cap → read + signature → optional shrink → send cap + base64.
     * @throws IllegalArgumentException with the user-facing reason; the tool executor turns it into a text result
     */
    public static Picture load(Path file) {
        return load(file, file.toAbsolutePath().normalize().toString());
    }

    /**
     * Same as {@link #load(Path)}; {@code displayPath} is the path in the caller's own dialect (R-RP-7)
     * and is the only path named in the result and in every error text.
     */
    public static Picture load(Path file, String displayPath) {
        var abs = file.toAbsolutePath().normalize();
        var mime = MIME.get(extension(abs));
        if (mime == null) {
            throw new IllegalArgumentException("unsupported picture type: " + displayExtension(abs)
                    + " (" + SUPPORTED + ") — " + displayPath);
        }
        try {
            long size = Files.size(abs);
            if (size > MAX_DECODE_BYTES) {
                throw new IllegalArgumentException(String.format(Locale.ROOT,
                        "picture too large: %.1f MB, max 4 MB — %s", size / (1024.0 * 1024.0), displayPath));
            }
            var bytes = Files.readAllBytes(abs);
            if (!validSignature(bytes, extension(abs))) {
                throw new IllegalArgumentException("not a valid " + extension(abs) + " picture — " + displayPath);
            }
            if (size > SHRINK_ABOVE) {
                var jpeg = SHRINK.toJpeg(bytes);
                if (jpeg.isPresent() && (jpeg.get().length <= MAX_BYTES || size > MAX_BYTES)) {
                    bytes = jpeg.get();
                    mime = "image/jpeg";
                }
            }
            if (bytes.length > MAX_BYTES) {
                throw new IllegalArgumentException(String.format(Locale.ROOT,
                        "picture too large: %.1f MB, max 4 MB — %s", size / (1024.0 * 1024.0), displayPath));
            }
            return new Picture(displayPath, mime, Base64.getEncoder().encodeToString(bytes), bytes.length, size);
        } catch (NoSuchFileException e) {
            throw new IllegalArgumentException("File not found: " + displayPath);
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot read picture: " + displayPath + " (" + e.getMessage() + ")");
        }
    }

    private static boolean validSignature(byte[] bytes, String ext) {
        return switch (ext) {
            case "png" -> matches(bytes, 0, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a);
            case "jpg", "jpeg" -> matches(bytes, 0, 0xff, 0xd8, 0xff);
            case "gif" -> matches(bytes, 0, 'G', 'I', 'F', '8', '7', 'a')
                    || matches(bytes, 0, 'G', 'I', 'F', '8', '9', 'a');
            case "webp" -> matches(bytes, 0, 'R', 'I', 'F', 'F') && matches(bytes, 8, 'W', 'E', 'B', 'P');
            default -> false;
        };
    }

    private static boolean matches(byte[] bytes, int offset, int... signature) {
        if (bytes.length < offset + signature.length) return false;
        for (int i = 0; i < signature.length; i++) {
            if (Byte.toUnsignedInt(bytes[offset + i]) != signature[i]) return false;
        }
        return true;
    }

    private static String extension(Path file) {
        var name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String displayExtension(Path file) {
        var ext = extension(file);
        return ext.isEmpty() ? "(no extension)" : "." + ext;
    }
}
