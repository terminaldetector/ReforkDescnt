// Optional, offline migration of the NeoForge flight profiles.
// Run from the profile root after closing the game. Only edit known single-line settings.
import java.io.IOException;
import java.nio.file.*;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.*;

public final class FlightProfile {
    private static String read(Path file) throws IOException {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) > 262144)
            throw new IOException("Expected Sol profile configuration in " + file);
        return Files.readString(file);
    }

    static String cubes(String text) {
        if (!Pattern.compile("(?m)^\\h*\"positionPacking\"\\h*:\\h*\"HUGE\"").matcher(text).find())
            throw new IllegalArgumentException("This profile does not use HUGE");
        // Remove only the old template's one-worker override. Zero means one, not auto.
        // Never eat a trailing comment or remove the final entry and leave a dangling comma.
        text = text.replaceFirst("(?m)^\\h*\"maxConcurrentCubeGeneration\"\\h*:\\h*1\\h*,\\h*\\R", "")
                .replaceFirst("(?m)^(?<prefix>\\h*\"generationBatchHeight\"\\h*:\\h*)4(?=\\h*[,\\r\\n])", "${prefix}6");
        if (!text.contains("\"generationBatchHeight\"")) {
            String newline = text.contains("\r\n") ? "\r\n" : "\n";
            text = text.replaceFirst("(?m)^(\\h*)(?=\"positionPacking\")",
                    "$1\"generationBatchHeight\": 6," + newline + "$1");
        }
        return text;
    }

    // A null value restores the DH thread default only on the previous two-thread profile.
    static String option(String text, String table, String key, String value) {
        String newline = text.contains("\r\n") ? "\r\n" : "\n";
        var header = Pattern.compile("(?m)^\\h*\\[" + Pattern.quote(table) + "]\\h*(?:#[^\\r\\n]*)?\\R").matcher(text);
        if (!header.find()) {
            if (value == null) return text;
            throw new IllegalArgumentException("Missing DH table " + table);
        }
        int start = header.end();
        var next = Pattern.compile("(?m)^\\h*\\[").matcher(text);
        int end = next.find(start) ? next.start() : text.length();
        var line = Pattern.compile("(?m)^\\h*" + Pattern.quote(key) + "\\h*=\\h*([^#\\s]+)").matcher(text).region(start, end);
        if (value == null) {
            if (!line.find() || !line.group(1).equals("2")) return text;
            return text.substring(0, line.start()) + text.substring(line.end());
        }
        if (line.find())
            return text.substring(0, line.start(1)) + value + text.substring(line.end(1));
        return text.substring(0, start) + "    " + key + " = " + value + newline + text.substring(start);
    }

    static String horizons(String text, String mode) {
        text = option(text, "common.worldGenerator", "pauseIfMovingQuickly", "false");
        text = option(text, "common.worldGenerator", "limitIfServerUnhealthy", "true");
        if (mode.equals("keep")) return text;
        String quality = "client.advanced.graphics.quality";
        boolean far = mode.equals("far");
        // Keep the existing worker limit on orbit. More vertical coverage alone
        // is costly enough, particularly when flying over an empty database.
        if (mode.equals("orbit")) {
            text = option(text, quality, "lodChunkRenderDistanceRadius", "384");
            return option(text, quality, "cubicVerticalRenderDistanceRadius", "320");
        }
        // Only the opt-in far preset relaxes the shipped DH worker cap. Let
        // DH decide on the game JVM, not the JVM running this installer.
        if (far) text = option(text, "common.multiThreading", "numberOfThreads", null);
        text = option(text, quality, "lodChunkRenderDistanceRadius", far ? "384" : "96");
        return option(text, quality, "cubicVerticalRenderDistanceRadius", far ? "96" : "32");
    }

    private static void write(Path file, String text) throws IOException {
        Path tmp = Files.createTempFile(file.getParent(), "sol71-", ".tmp");
        try {
            Files.writeString(tmp, text);
            Files.move(tmp, file, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1 || !args[0].matches("keep|far|light|orbit"))
            throw new IllegalArgumentException("Close Minecraft. From a Sol profile use FlightProfile keep, far, light or orbit");
        Path dir = Path.of("config");
        if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) throw new IOException("Run from a Sol profile");
        Path bcc = dir.resolve("bettercubicchunks.json"), dh = dir.resolve("DistantHorizons.toml");
        String beforeBcc = read(bcc), beforeDh = read(dh);
        String afterBcc = cubes(beforeBcc), afterDh = horizons(beforeDh, args[0]);
        if (beforeBcc.equals(afterBcc) && beforeDh.equals(afterDh)) {
            System.out.println("Already configured.");
            return;
        }
        Path backup = Files.createTempDirectory(Path.of("."), "Sol71-backup-");
        Files.copy(bcc, backup.resolve(bcc.getFileName()));
        Files.copy(dh, backup.resolve(dh.getFileName()));
        System.out.println("Original configurations saved in " + backup);
        if (!beforeBcc.equals(afterBcc)) write(bcc, afterBcc);
        if (!beforeDh.equals(afterDh)) write(dh, afterDh);
        System.out.println("Flight streaming profile applied. Start Minecraft.");
    }
}
