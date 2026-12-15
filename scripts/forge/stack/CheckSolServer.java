import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** Read-only preflight for the distributed NeoForge profile. Run with Java 21 source mode. */
public final class CheckSolServer {
    private static final Pattern PACKING = Pattern.compile("\"positionPacking\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern MOD = Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"'](drmd|bettercubicchunks|create|distanthorizons)[\"']");
    private static int errors;

    private static void error(String reason) {
        System.err.println("ERROR  " + reason);
        errors++;
    }

    private static String digest(Path f) throws Exception {
        var sha = MessageDigest.getInstance("SHA-256");
        try (var stream = Files.newInputStream(f)) {
            byte[] buf = new byte[65536];
            for (int size; (size = stream.read(buf)) != -1; ) sha.update(buf, 0, size);
        }
        return HexFormat.of().formatHex(sha.digest());
    }

    private static void checkMods(Path root) throws Exception {
        var wanted = new HashMap<String, String>();
        for (var line : Files.readAllLines(root.resolve("SHA256SUMS.txt"))) {
            String[] parts = line.split("  ", 2);
            if (parts.length == 2 && parts[1].startsWith("mods/") && parts[1].endsWith(".jar"))
                wanted.put(parts[0], parts[1]);
        }
        if (wanted.size() != 4) error("Expected four bundled mods in SHA256SUMS.txt.");
        var seen = new HashMap<String, Path>();
        try (var files = Files.newDirectoryStream(root.resolve("mods"), "*.jar")) {
            for (var path : files) {
                if (!Files.isRegularFile(path)) continue;
                try (var jar = new ZipFile(path.toFile())) {
                    var entry = jar.getEntry("META-INF/neoforge.mods.toml");
                    if (entry == null) entry = jar.getEntry("META-INF/mods.toml");
                    if (entry == null) continue;
                    var text = new String(jar.getInputStream(entry).readNBytes(262144), java.nio.charset.StandardCharsets.UTF_8);
                    var id = MOD.matcher(text);
                    if (!id.find()) continue;
                    var previous = seen.putIfAbsent(id.group(1), path);
                    if (previous != null) error("Duplicate " + id.group(1) + " in " + previous + " and " + path);
                    if (wanted.remove(digest(path)) == null) error("Unexpected build of " + id.group(1) + " in " + path);
                    else System.out.println("OK  " + id.group(1) + "  " + path.getFileName());
                } catch (IOException broken) {
                    error("Cannot read " + path + "  " + broken.getMessage());
                }
            }
        }
        for (var missing : wanted.values()) error("Missing exact packaged file " + missing);
    }

    public static void main(String[] args) throws Exception {
        Path root = args.length == 0 ? Path.of(".") : Path.of(args[0]);
        Path config = root.resolve("config/bettercubicchunks.json");
        String json = Files.isRegularFile(config) ? Files.readString(config) : "";
        var packing = PACKING.matcher(json.replaceAll("(?m)//.*$", "").replaceAll("(?s)/\\*.*?\\*/", ""));
        String mode = packing.find() ? packing.group(1) : "missing (defaults to TALL)";
        if (!"HUGE".equals(mode) || packing.find())
            error("Expected exactly one positionPacking=HUGE in " + config + ", found " + mode
                    + ". Use a fresh world. Never switch packing on an existing world.");
        else System.out.println("OK  Better Cubic Chunks  HUGE");
        var properties = new Properties();
        Path file = root.resolve("server.properties");
        if (Files.isRegularFile(file)) {
            try (var in = Files.newInputStream(file)) { properties.load(in); }
            String preset = properties.getProperty("level-type", "minecraft:normal");
            System.out.println("INFO  World preset for new saves only  " + preset);
            if (preset.equals("minecraft:normal") || preset.equals("default"))
                System.out.println("INFO  For a new planetary world use drmd:continuum_realism with the engineered_huge pack.");
            if (!Boolean.parseBoolean(properties.getProperty("allow-flight")))
                System.out.println("WARN  For free 6DoF flight, review allow-flight in server.properties.");
        }
        if (!Files.isRegularFile(root.resolve("SHA256SUMS.txt"))) error("Copy SHA256SUMS.txt from the same bundle.");
        else if (!Files.isDirectory(root.resolve("mods"))) error("Missing mods directory.");
        else checkMods(root);
        if (errors != 0) System.exit(1);
        System.out.println("Sol profile matches. World data and login settings were not changed.");
    }
}
