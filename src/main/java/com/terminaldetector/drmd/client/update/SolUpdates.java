package com.terminaldetector.drmd.client.update;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.net.ssl.HttpsURLConnection;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.zip.ZipFile;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Only public, published releases of the pinned project. All I/O runs on the update worker. */
public final class SolUpdates {
    private static final String REPO = "terminaldetector/ReforkDescnt";
    private static final URI FEED = URI.create("https://api.github.com/repos/" + REPO + "/releases?per_page=20");
    private static final int MAX_FEED = 2 * 1024 * 1024;
    private static final long MAX_JAR = 32L * 1024 * 1024;
    private static final Set<String> CDN = Set.of("release-assets.githubusercontent.com",
            "objects.githubusercontent.com", "github-releases.githubusercontent.com");

    private SolUpdates() {}

    public record Release(String version, String sha256, long bytes) {
        public Release {
            if (!SolInstaller.FILE.matcher(fileName(version)).matches()
                    || !sha256.matches("[0-9a-f]{64}") || bytes < 1 || bytes > MAX_JAR)
                throw new IllegalArgumentException("Invalid release metadata");
        }
        private URI uri() {
            return URI.create("https://github.com/" + REPO + "/releases/download/v" + version + "/" + fileName(version));
        }
        public Path staged(Path root) {
            return root.resolve("ungravity-updates").resolve(fileName(version));
        }
    }

    public static String fileName(String version) {
        return "drmd-6dof-" + version + ".jar";
    }

    private static long order(Matcher m) {
        return Long.parseLong(m.group(2)) * 100_000_000L + Long.parseLong(m.group(4));
    }

    static Optional<Release> select(String installed, String feed) throws IOException {
        Matcher current = SolInstaller.FILE.matcher(fileName(installed));
        if (!current.matches()) throw new IOException("Unsupported installed version");
        long best = order(current);
        Release candidate = null;
        for (var value : JsonParser.parseString(feed).getAsJsonArray()) {
            JsonObject row = value.getAsJsonObject();
            if (row.get("draft").getAsBoolean() || row.get("prerelease").getAsBoolean()) continue;
            String tag = row.get("tag_name").getAsString();
            if (!tag.startsWith("v1.1.36-stage-b.12.")) continue;
            for (var entry : row.getAsJsonArray("assets")) {
                var file = entry.getAsJsonObject();
                var m = SolInstaller.FILE.matcher(file.get("name").getAsString());
                if (!m.matches() || !m.group(3).equals(current.group(3)) || !tag.equals("v" + m.group(1))
                        || order(m) <= best || !"uploaded".equals(file.get("state").getAsString())) continue;
                var digest = file.get("digest");
                if (digest == null || digest.isJsonNull() || !digest.getAsString().matches("sha256:[a-f0-9]{64}"))
                    throw new IOException("Missing GitHub SHA-256");
                candidate = new Release(m.group(1), digest.getAsString().substring(7), file.get("size").getAsLong());
                best = order(m);
            }
        }
        return Optional.ofNullable(candidate);
    }

    public static Optional<Release> check(String installed) throws IOException {
        try (var data = new java.io.ByteArrayOutputStream()) {
            read(FEED, data, MAX_FEED);
            return select(installed, data.toString(StandardCharsets.UTF_8));
        }
    }

    static boolean allowedRedirect(URI target) {
        return "https".equals(target.getScheme()) && target.getHost() != null && CDN.contains(target.getHost())
                && target.getUserInfo() == null && (target.getPort() == -1 || target.getPort() == 443);
    }

    private static void read(URI uri, OutputStream out, long limit) throws IOException {
        // GitHub signs asset links for its own CDN. Never trust URLs in the JSON or send credentials.
        for (int redirects = 0; redirects < 3; redirects++) {
            HttpsURLConnection connection = (HttpsURLConnection) uri.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(15_000);
            connection.setRequestProperty("User-Agent", "Ungravity-Sol/1.21.1");
            connection.setRequestProperty("Accept", uri.equals(FEED) ? "application/vnd.github+json" : "application/octet-stream");
            try {
                int code = connection.getResponseCode();
                if (code >= 300 && code < 400 && !uri.equals(FEED)) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || !allowedRedirect(URI.create(location)))
                        throw new IOException("Unexpected release asset redirect");
                    uri = URI.create(location);
                    continue;
                }
                if (code != 200) throw new IOException("GitHub HTTP " + code);
                if (connection.getContentLengthLong() > limit) throw new IOException("Oversized GitHub response");
                try (InputStream input = connection.getInputStream()) {
                    byte[] buf = new byte[65536];
                    long total = 0;
                    for (int n; (n = input.read(buf)) != -1;) {
                        if ((total += n) > limit) throw new IOException("Oversized GitHub response");
                        out.write(buf, 0, n);
                    }
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    public static void download(Path root, Release release) throws IOException {
        Path target = release.staged(root);
        Path directory = target.getParent();
        if (Files.notExists(directory, NOFOLLOW_LINKS)) Files.createDirectory(directory);
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw new IOException("Unsafe staging directory");
        if (Files.exists(target, NOFOLLOW_LINKS)) {
            verify(target, release);
            return;
        }
        Path part = Files.createTempFile(directory, "sol-", ".part");
        try {
            try (var output = Files.newOutputStream(part, NOFOLLOW_LINKS)) {
                read(release.uri(), output, release.bytes());
            }
            verify(part, release);
            Files.move(part, target);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static byte[] metadata(ZipFile jar, String path) throws IOException {
        var entry = jar.getEntry(path);
        if (entry == null || entry.getSize() < 1 || entry.getSize() > 65536) throw new IOException("Invalid " + path);
        try (var in = jar.getInputStream(entry)) {
            return in.readNBytes(65536);
        }
    }

    static void verify(Path file, Release release) throws IOException {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) != release.bytes()
                || !SolInstaller.digest(file).equals(release.sha256())) throw new IOException("Update integrity check failed");
        try (var jar = new ZipFile(file.toFile())) {
            var manifest = new Manifest(new ByteArrayInputStream(metadata(jar, "META-INF/MANIFEST.MF")));
            boolean neo = release.version().contains("-neoforge.");
            var toml = new String(metadata(jar, neo ? "META-INF/neoforge.mods.toml" : "META-INF/mods.toml"),
                    StandardCharsets.UTF_8);
            if (!release.version().equals(manifest.getMainAttributes().getValue("Implementation-Version"))
                    || !toml.contains("modId=\"drmd\"") || !toml.contains("modId=\"minecraft\"")
                    || !toml.contains("versionRange=\"[1.21.1,1.21.2)\"")
                    || !toml.contains(neo ? "modId=\"neoforge\"" : "modId=\"forge\""))
                throw new IOException("Mismatched Ungravity version, loader or Minecraft target");
        }
    }
}
