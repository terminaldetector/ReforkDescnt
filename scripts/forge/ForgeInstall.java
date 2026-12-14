package com.terminaldetector.ungravity.setup;

import javax.swing.*;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Plain Java 21 entry point for java -jar. No mod class or Forge event ever calls it. */
public final class ForgeInstall {
    private static final String CONFIG = "config/bettercubicchunks.json";
    private static final String LOCATOR = "mods/ungravity-cubic-locator.jar";
    private static final String PLATFORM = "mods/ungravity/ungravity-cubic-platform.jar";
    private static final String USAGE = "java -jar <Sol.jar> forge <папка профиля> [--offline]";
    private static final int MAX_PROVIDER = 1_000_000;

    private static byte[] resource(String name) throws IOException {
        try (var in = ForgeInstall.class.getResourceAsStream("/META-INF/ungravity/" + name)) {
            if (in == null) throw new IOException("В JAR отсутствует " + name);
            return in.readAllBytes();
        }
    }

    private static boolean matches(byte[] data, String hash) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)).equals(hash);
    }

    private static byte[] provider(Properties spec, Path self, boolean offline) throws Exception {
        String hash = spec.getProperty("sha"), name = spec.getProperty("name");
        var cache = Path.of(System.getProperty("user.home"), ".ungravity", "downloads", hash);
        for (Path file : List.of(self.resolveSibling(name), cache)) {
            if (Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) <= MAX_PROVIDER) {
                byte[] data = Files.readAllBytes(file);
                if (matches(data, hash)) return data;
            }
        }
        if (offline) throw new IOException("Положите проверенный " + name + " рядом с установщиком.");
        var request = HttpRequest.newBuilder(URI.create(spec.getProperty("url"))).timeout(Duration.ofSeconds(90))
                .header("User-Agent", "Ungravity-Sol-Setup/1 Minecraft-1.21.1").build();
        var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL);
        String proxy = System.getenv("HTTPS_PROXY");
        if (proxy != null && !proxy.isBlank() && System.getProperty("https.proxyHost") == null) {
            var uri = URI.create(proxy);
            if ("http".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null)
                builder.proxy(java.net.ProxySelector.of(new java.net.InetSocketAddress(uri.getHost(),
                        uri.getPort() < 0 ? 80 : uri.getPort())));
        }
        try (var client = builder.build()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var stream = response.body()) {
                if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
                byte[] bytes = stream.readNBytes(MAX_PROVIDER + 1);
                if (bytes.length > MAX_PROVIDER || !matches(bytes,hash)) throw new IOException("Ошибка SHA-256");
                try {
                    Files.createDirectories(cache.getParent());
                    Path temp = Files.createTempFile(cache.getParent(), "sol-", ".part");
                    try {
                        Files.write(temp, bytes);
                        Files.move(temp, cache, StandardCopyOption.REPLACE_EXISTING);
                    } finally { Files.deleteIfExists(temp); }
                } catch (IOException ignored) {
                    // Read-only home directories are supported. Installation does not depend on the cache.
                }
                return bytes;
            }
        } catch (IOException ex) {
            throw new IOException(ex.getMessage() + ". Для установки без сети положите рядом с JAR файл " + name, ex);
        }
    }

    private static boolean occupied(Path path) throws IOException {
        if (!Files.exists(path, NOFOLLOW_LINKS)) return false;
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)) return true;
        try (var files = Files.list(path)) { return files.findAny().isPresent(); }
    }

    private static void install(Path folder, boolean offline) throws Exception {
        Path root = folder.toAbsolutePath().normalize();
        if (root.getParent() == null || Set.of("mods","config","saves").contains(root.getFileName().toString().toLowerCase(Locale.ROOT)))
            throw new IOException("Выберите папку профиля Minecraft, содержащую mods и config.");
        for (var child : List.of("mods","mods/ungravity","config")) {
            var path = root.resolve(child);
            if (Files.exists(path, NOFOLLOW_LINKS) && !Files.isDirectory(path, NOFOLLOW_LINKS))
                throw new IOException("Ожидалась обычная папка " + path);
        }
        var config = root.resolve(CONFIG);
        boolean configured = Files.exists(config, NOFOLLOW_LINKS);
        if (configured) {
            if (!Files.isRegularFile(config, NOFOLLOW_LINKS) || Files.size(config) > 65536 ||
                    !Files.readString(config).lines().anyMatch(line -> line.trim().matches("\"positionPacking\"\\s*:\\s*\"HUGE\"\\s*,?")))
                throw new IOException("Другой формат высоты в " + config);
        } else if (occupied(root.resolve("saves")) || occupied(root.resolve("world"))
                || Files.exists(root.resolve("server.properties")))
            throw new IOException("Для HUGE нужен отдельный профиль без старых сохранений.");
        var self = Path.of(ForgeInstall.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
        var spec = new Properties();
        spec.load(new java.io.ByteArrayInputStream(resource("provider.properties")));
        String library = "mods/ungravity/" + spec.getProperty("name");
        var pending = new LinkedHashMap<String,byte[]>();
        if (!configured) pending.put(CONFIG, resource(CONFIG));
        pending.put(PLATFORM, resource(PLATFORM));
        pending.put("mods/drmd-6dof-" + ForgeInstall.class.getPackage().getImplementationVersion() + ".jar", Files.readAllBytes(self));
        pending.put(LOCATOR, resource(LOCATOR)); // Publish the early loader last.
        for (String dir : List.of("mods", "mods/ungravity")) {
            if (!Files.isDirectory(root.resolve(dir))) continue;
            try (var files = Files.list(root.resolve(dir))) {
                for (Path path : files.toList()) {
                    String key = dir + "/" + path.getFileName();
                    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (key.equals(library) || pending.containsKey(key)) continue;
                    if (name.endsWith(".jar") && (path.equals(self) || name.startsWith("drmd-") ||
                            name.startsWith("bettercubicchunks") || name.startsWith("ungravity-cubic-") ||
                            name.startsWith("create-") || name.startsWith("distanthorizons")))
                        throw new IOException("Конфликт версий в профиле. Уберите " + path);
                }
            }
        }
        for (var it = pending.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            var path = root.resolve(entry.getKey());
            if (!Files.exists(path, NOFOLLOW_LINKS)) continue;
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) != entry.getValue().length
                    || !Arrays.equals(entry.getValue(), Files.readAllBytes(path)))
                throw new IOException("Конфликт версии " + path);
            it.remove();
        }
        var installed = root.resolve(library);
        if (Files.exists(installed, NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(installed, NOFOLLOW_LINKS) || Files.size(installed) > MAX_PROVIDER
                    || !matches(Files.readAllBytes(installed), spec.getProperty("sha")))
                throw new IOException("Ошибка SHA-256 " + installed);
        } else pending.putFirst(library, provider(spec, self, offline));

        Files.createDirectories(root);
        var staging = Files.createTempDirectory(root, ".sol-install-");
        var added = new ArrayList<Path>();
        try {
            for (var entry : pending.entrySet())
                Files.write(staging.resolve(Path.of(entry.getKey()).getFileName()),entry.getValue(), StandardOpenOption.CREATE_NEW);
            for (String key : pending.keySet()) {
                var destination = root.resolve(key);
                Files.createDirectories(destination.getParent());
                Files.move(staging.resolve(destination.getFileName()), destination);
                added.add(destination);
            }
        } catch (IOException failure) {
            for (Path path : added.reversed()) {
                try { Files.deleteIfExists(path); } catch (IOException rollback) { failure.addSuppressed(rollback); }
            }
            throw failure;
        } finally {
            try (var files = Files.list(staging)) { for (var file : files.toList()) Files.deleteIfExists(file); }
            Files.deleteIfExists(staging);
        }
    }

    public static void main(String[] args) {
        System.setProperty("java.net.useSystemProxies", "true");
        boolean gui = args.length == 0 && !GraphicsEnvironment.isHeadless();
        if (Arrays.equals(args, new String[]{"--help"})) { System.out.println(USAGE); return; }
        try {
            Path root;
            if (gui) {
                var picker = new JFileChooser();
                picker.setDialogTitle("Ungravity + Better Cubic Chunks · Новый профиль Forge 52.1.2 · Закройте игру");
                picker.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                if (picker.showDialog(null, "Установить HUGE") != JFileChooser.APPROVE_OPTION) return;
                root = picker.getSelectedFile().toPath();
            } else {
                if (args.length < 2 || args.length > 3 || !"forge".equals(args[0]) || args[1].isBlank()
                        || (args.length == 3 && !"--offline".equals(args[2]))) throw new IOException(USAGE);
                root = Path.of(args[1]);
            }
            JDialog progress = null;
            if (gui) {
                progress = new JOptionPane("Подготовка адаптеров и проверка Better Cubic Chunks…",
                        JOptionPane.INFORMATION_MESSAGE, JOptionPane.DEFAULT_OPTION, null, new Object[0])
                        .createDialog("Ungravity · Forge 52.1.2");
                progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
                progress.setModal(false);
                progress.setVisible(true);
            }
            try { install(root, args.length == 3); }
            finally { if (progress != null) progress.dispose(); }
            String status = "Ungravity и Better Cubic Chunks установлены. Запустите Forge 52.1.2 в " + root;
            if (gui) JOptionPane.showMessageDialog(null, status);
            else System.out.println(status);
        } catch (Exception failed) {
            if (gui) JOptionPane.showMessageDialog(null, failed.getMessage(), "Ungravity", JOptionPane.ERROR_MESSAGE);
            System.err.println(failed);
            System.exit(1);
        }
    }
}
