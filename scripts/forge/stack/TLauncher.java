import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Activate one isolated TL MODS pack. No account files or shared Minecraft mods directories. */
final class TLauncher {
    private static final String EXTRA = "TLauncherAdditional.json";
    private static final String HELP = "Создайте в TL MODS отдельную сборку Minecraft 1.21.1 с NeoForge 21.1.219 или Forge 52.1.2. Закройте игру и лаунчер. Можно перетащить папку сборки на TLauncher.cmd.";
    private static final String OFF = ".deactivation";
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().setPrettyPrinting().create();

    private record Pack(Path root, String loader, Path descriptor, String raw, JsonObject data, JsonObject base) {
        @Override public String toString() { return root.getFileName() + "  ·  " + loader + "  ·  " + root; }
    }

    private static String read(Path file) throws IOException {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) > 16 * 1024 * 1024)
            throw new IOException("Проверьте файл " + file);
        return Files.readString(file);
    }

    private static JsonObject object(JsonObject parent, String name) {
        return parent.has(name) && parent.get(name).isJsonObject() ? parent.getAsJsonObject(name) : new JsonObject();
    }

    private static String value(JsonObject parent, String name) {
        return parent.has(name) && parent.get(name).isJsonPrimitive() ? parent.get(name).getAsString() : "";
    }

    private static JsonObject version(JsonObject data) { return object(object(data, "modpack"), "version"); }

    private static Pack inspect(Path dir) throws IOException {
        if (!Files.isDirectory(dir, NOFOLLOW_LINKS) || dir.getFileName() == null) return null;
        var main = dir.resolve(dir.getFileName() + ".json");
        var file = dir.resolve(EXTRA);
        if (!Files.exists(file)) file = main;
        if (!Files.exists(file)) return null;
        var raw = read(file);
        var data = JsonParser.parseString(raw).getAsJsonObject();
        var pack = version(data);
        if (pack.size() == 0) return null;
        var base = file.equals(main) || !Files.exists(main) ? data : JsonParser.parseString(read(main)).getAsJsonObject();
        String game = value(pack, "gameVersion");
        if (game.isEmpty()) game = value(object(pack, "gameVersionDTO"), "name");
        if (!game.equals("1.21.1")) return null;
        String build = value(pack, "forgeVersion");
        if (build.isEmpty()) build = value(object(pack, "forgeVersionDTO"), "name");
        String hint = (value(base, "inheritsFrom") + " " + build + " " +
                pack.get("minecraftVersionName") + " " + pack.get("minecraftVersionTypes")).toLowerCase(Locale.ROOT);
        if (hint.contains("fabric") || hint.contains("quilt")) return null;
        var libs = base.get("libraries");
        if (libs != null && libs.isJsonArray()) {
            for (var lib : libs.getAsJsonArray()) {
                if (!lib.isJsonObject()) continue;
                var name = value(lib.getAsJsonObject(), "name").split(":");
                if (name.length < 3) continue;
                if (name[1].equals("fabric-loader") || name[1].equals("quilt-loader")) return null;
                if (name[0].equals("net.neoforged") && name[1].equals("neoforge")) {
                    if (!name[2].equals("21.1.219")) return null;
                    hint += " neoforge " + name[2];
                }
                if (name[0].equals("net.minecraftforge") && name[1].equals("forge")) {
                    if (!name[2].equals("1.21.1-52.1.2")) return null;
                    hint += " forge " + name[2];
                }
            }
        }
        boolean neo = Pattern.compile("(?<![0-9.])21\\.1\\.219(?![0-9.])").matcher(hint).find();
        boolean forge = Pattern.compile("(?<![0-9.])52\\.1\\.2(?![0-9.])").matcher(hint).find();
        if (neo == forge || (forge && hint.contains("neoforge"))) return null;
        if (build.matches("[0-9.]+") && !build.equals(neo ? "21.1.219" : "52.1.2")) return null;
        return new Pack(dir, neo ? "neoforge" : "forge", file, raw, data, base);
    }

    private static Set<Path> roots() {
        Path home = Path.of(System.getProperty("user.home"));
        Path app = Path.of(System.getenv().getOrDefault("APPDATA", home.toString()));
        var roots = new LinkedHashSet<Path>();
        roots.add(app.resolve(".minecraft"));
        for (Path settings : List.of(app.resolve(".tlauncher/tlauncher-2.0.properties"),
                app.resolve(".minecraft/tlauncher/tlauncher-2.0.properties"), home.resolve(".tlauncher/tlauncher-2.0.properties"))) {
            if (!Files.isRegularFile(settings, NOFOLLOW_LINKS)) continue;
            Properties props = new Properties();
            try (var in = Files.newInputStream(settings)) {
                props.load(in);
                var game = Path.of(props.getProperty("minecraft.gamedir", ""));
                if (game.isAbsolute()) roots.add(game.normalize());
            } catch (IOException | IllegalArgumentException ignored) { /* Manual folder selection remains available. */ }
        }
        return roots;
    }

    private static Pack select(Path chosen) throws IOException {
        var packs = new ArrayList<Pack>();
        for (Path base : chosen == null ? roots() : Set.of(chosen)) {
            if (chosen != null && !Files.isDirectory(base.resolve("versions")) &&
                    !base.endsWith("versions")) {
                var pack = inspect(base);
                if (pack != null) return pack;
                throw new IOException("Несовместимая сборка " + base + ". " + HELP);
            }
            var versions = base.endsWith("versions") ? base : base.resolve("versions");
            if (!Files.isDirectory(versions, NOFOLLOW_LINKS)) continue;
            try (var list = Files.list(versions)) {
                for (Path dir : list.sorted().toList()) {
                    try {
                        var pack = inspect(dir);
                        if (pack != null) packs.add(pack);
                    } catch (IOException | JsonParseException | IllegalStateException ex) {
                        System.err.println("Пропущен профиль " + dir.getFileName() + " — не удалось прочитать настройки.");
                    }
                }
            }
        }
        if (packs.isEmpty()) throw new IOException(HELP);
        if (packs.size() == 1) return packs.getFirst();
        for (int i = 0; i < packs.size(); i++) System.out.println((i + 1) + ". " + packs.get(i));
        System.out.println("Введите номер сборки. Для отмены нажмите Enter.");
        String line = new BufferedReader(new InputStreamReader(System.in)).readLine();
        if (line != null && line.matches("[1-9][0-9]{0,4}") && Integer.parseInt(line) <= packs.size())
            return packs.get(Integer.parseInt(line) - 1);
        throw new IOException("Выбор отменён.");
    }

    private record Edit(Path file, String before, String after) {}
    private final List<Edit> changes = new ArrayList<>();
    private final Map<Path,UngravitySetup.Entry> backups = new LinkedHashMap<>();
    private final Map<Path,UngravitySetup.Entry> previous = new LinkedHashMap<>();
    private final Pack pack;

    private void allowPrevious(int build, String forge, String neo) {
        String name = "mods/drmd-6dof-1.1.36-stage-b.12.9-" + pack.loader + "." + build + ".jar";
        var item = new UngravitySetup.Entry(pack.loader, name, pack.loader.equals("forge") ? forge : neo, "-");
        previous.put(pack.root.resolve(name), item);
    }

    boolean verifiedPrevious(Path path) throws IOException {
        var item = previous.get(path);
        return item != null && UngravitySetup.matches(path, item);
    }

    void inspectRenderers(RenderStack renderers) {
        // A launcher can inject OptiFine as a library without creating a mods/*.jar.
        var libs = pack.base.get("libraries");
        if (libs != null && libs.isJsonArray()) {
            for (var lib : libs.getAsJsonArray()) {
                if (!lib.isJsonObject()) continue;
                var parts = value(lib.getAsJsonObject(), "name").split(":");
                if (parts.length >= 3 && parts[0].equalsIgnoreCase("optifine") && parts[1].equalsIgnoreCase("OptiFine"))
                    renderers.library(parts[2]);
            }
        }
        var mods = version(pack.data).get("mods");
        if (mods == null || !mods.isJsonArray()) return;
        for (var item : mods.getAsJsonArray()) {
            if (!item.isJsonObject()) continue;
            var mod = item.getAsJsonObject();
            var state = value(mod, "stateGameElement");
            if (!state.isEmpty() && !state.equalsIgnoreCase("ACTIVE")) continue;
            var path = value(object(object(mod,"version"),"metadata"),"path");
            if (path.toLowerCase(Locale.ROOT).endsWith(".jar")) renderers.name(path);
        }
    }

    private TLauncher(Pack pack, List<UngravitySetup.Entry> entries) throws IOException {
        this.pack = pack;
        var current = entries.stream().filter(e -> e.name().startsWith("mods/drmd-")).findFirst().orElseThrow();
        allowPrevious(14, "746cc4bac460eb9530d64d1d3435d55e44be27f4ba9d623463de01e6ec5ef79c",
                "e6ed05880afa48a12233089d81beeaea12afcf587fb3c3f1c389ce638a5140b8");
        allowPrevious(15, "48fc32f73c0bb44f00e3f261ac5d78d22eeb077b07efac39934458007d782a71",
                "80eaebd39b54aa258e3eb9400680764d794d5b19d4a97e81bf17064de4b0d2bb");
        allowPrevious(16, "aca3b43fbd0566da278de530635ede7b2118719d40987a2405bb0060072e2c57",
                "d6bfb310b4e6742d5c9c19e3590fbe578781472d9235818aa1af087fe38cc35f");
        allowPrevious(17, "db4e1210193a2c3d8a3eba1abba5e47b298b2c77e3919c5f225c79a31753608d",
                "0ad26e242d906ff3a87c089070473b67034394e1482841e48ea9775c1a78c62a");
        allowPrevious(18, "623b982a2978e832eb3071fe826aa8eadb759a00e0ea8d2d37d9a87255a23b92",
                "383a4100e25603bedb29ecc9e66798dbb9778abf352d9d009db761cc1913d345");
        allowPrevious(19, "ed912a603d4bd638306f1507a254e09cea82f5408a266080e578681ac6024e78",
                "0e82e80f3a64580f9cbd47aa6e2d55e05680077405cfb0b9345414422d9c70df");
        allowPrevious(20, "322043dc85b2f0d518853dcc0b1a4d1c8948fd1d3d7e564e12e0beaff0220372",
                "96705c69609747cddc02dc2e33e786fb9b99856094872fe64e3e748898e97b5e");
        allowPrevious(21, "ff666f4e54bb2a30a4d01aeeffa82ee2d17c2e5c6d08ff679327c69eb4988733",
                "e123211c5ca8ed3fd6c0fe735159a7502bf9d05b6eb394ee58e8331f36aa01c1");
        allowPrevious(22, "4031f6a32fe3cbbdfa06c33b77fca5e43d2f9cae2533c4c582dd3d8a93a6ea91",
                "32f857a1edb117d42cdcf25897ccd223db69b795f3cb46f6ae174b2ae7c3c63d");
        allowPrevious(23, "a4859b1cdaffbce521600d009c1e31f986547c2344c44774c60878008b56f999",
                "6ce2d350adbd6daf013fa16f47263a021c36235423e776331b61b466056a4e06");
        allowPrevious(24, "b5f26b9c42bf954b50f902a0d4c938f5379fb218fd4ab8d07f2af556f5ad2d11",
                "b9f7a0a15fc2e9023eb78254378fd573627f6b4b0dc21a9f21b129a5c2b99740");
        allowPrevious(25, "dc7a187a77d4cc88259200ac842c1bb13435b9fe871af119601c25f56f474c55",
                "ffe8914f71206dff1c26ffe29bcaa38c57ade1aab1c9e9764c41d6250c6833d0");
        allowPrevious(26, "5163d29646645546a71a9025ef3c65c3970db410218b54ad51d011c8e1199702",
                "04cc90b6941fef9d36893032e7ed16b040d2dd571f5d455d3251f79124c6a22d");
        allowPrevious(27, "51b686f4eae0e9adeb028ae69a07497a5fc08bbc75bdc144f0c6da9ae483f05f",
                "4337b7f721406925246cd840da05fc9859d4ce5582b5b3233538c3368b4811d5");
        allowPrevious(28, "d96f26e46bf61af0b5a64a669a28cc3666d29913756f2e16addbf308ed122c51",
                "d6b90f0adc85dced8d36f351ac07f7b0c0ce67f4fd0e82073a92fbea5ea248d1");
        allowPrevious(29, "b92ae252612ed3b636ead74968d359842ef9a9e897f2ec675875cfc91dad9152",
                "04c32996cc320aa3654f04cd751d00508cdc497d021c10ad7e2d5151949e7b35");
        allowPrevious(30, "c1481022552de77a3b236aa931f7fab40f36dc4ed4fe3bfba75b78272c998fca",
                "cae341e07f2c122313c9b0a85e059e2ca9152c51c2538be895465c7166607765");
        allowPrevious(31, "78fcdb2f9b0cb7ea7751b43c2581105555f84dd991a093589b07a64869496cba",
                "e340100fb1a0aecf8ef6766793792fa0c00aa760f15c0a54039a24d209e76e74");
        allowPrevious(32, "73ef5db9d412ec87b90419866836025fbd7c62ab84f4892c0116b7ebe4357449",
                "5b5a3d69b77d323a0134db555205b5c7db44416f4beeb95f2e1d25df55ee5d9f");
        previous.remove(pack.root.resolve(current.name()));
        UngravitySetup.checkProfile(pack.root, entries, this, pack.loader);
        var upgrades = new HashSet<String>();
        for (var item : previous.values()) {
            for (var suffix : List.of("", OFF)) {
                var oldFile = pack.root.resolve(item.name() + suffix);
                if (!Files.exists(oldFile, NOFOLLOW_LINKS)) continue;
                if (!UngravitySetup.matches(oldFile, item))
                    throw new IOException("Не удалось подтвердить версию Ungravity " + oldFile);
                backups.put(oldFile, item);
                upgrades.add(item.name());
            }
        }
        var targets = new HashSet<String>();
        for (var item : entries) {
            if (!item.name().endsWith(".jar")) continue;
            targets.add(item.name().toLowerCase(Locale.ROOT));
            Path off = pack.root.resolve(item.name() + OFF);
            if (Files.exists(off, NOFOLLOW_LINKS)) {
                if (!UngravitySetup.matches(off, item)) throw new IOException("Другая версия отключённого файла " + off);
                backups.put(off, item);
            }
        }
        var mods = version(pack.data).get("mods");
        boolean edited = false;
        if (mods != null && !mods.isJsonNull()) {
            for (var element : mods.getAsJsonArray()) {
                var mod = element.getAsJsonObject();
                var meta = object(object(mod, "version"), "metadata");
                var path = value(meta, "path").replace('\\','/').toLowerCase(Locale.ROOT);
                if (path.endsWith(OFF)) path = path.substring(0, path.length() - OFF.length());
                if (!path.contains("/")) path = "mods/" + path;
                if (upgrades.contains(path)) {
                    if (!value(meta, "url").isBlank() && !value(mod, "userInstall").equalsIgnoreCase("true"))
                        throw new IOException("Эту версию Ungravity обновляет сам TL MODS. Выберите чистую сборку.");
                    meta.addProperty("path", current.name());
                    try (var data = UngravitySetup.resource(current.name())) {
                        byte[] bytes = data.readAllBytes();
                        meta.addProperty("size", bytes.length);
                        meta.addProperty("sha1", HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(bytes)));
                    } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
                    path = current.name();
                    edited = true;
                }
                if (!targets.contains(path)) continue;
                String state = value(mod, "stateGameElement");
                if (state.equalsIgnoreCase("NO_ACTIVE")) {
                    mod.addProperty("stateGameElement", state.equals("no_active") ? "active" : "ACTIVE");
                    edited = true;
                } else if (!state.isEmpty() && !state.equalsIgnoreCase("ACTIVE")) {
                    throw new IOException("TL MODS блокирует " + path + ". Проверьте совместимость сборки.");
                }
            }
        }
        if (edited) changes.add(new Edit(pack.descriptor, pack.raw, JSON.toJson(pack.data) + "\n"));
        Path config = pack.root.resolve("config/drmd.properties");
        String old = Files.exists(config, NOFOLLOW_LINKS) ? read(config) : null;
        String next = old == null ? "" : old;
        for (String key : List.of("hybridRender","levelSky","cubismFarView")) {
            var property = Pattern.compile("(?m)^[ \\t]*" + key + "(?:[ \\t]*[:=]|[ \\t]+)[^\\r\\n]*").matcher(next);
            if (property.find()) next = property.replaceAll(key + "=true");
            else next += (next.isEmpty() || next.endsWith("\n") ? "" : "\n") + key + "=true\n";
        }
        if (!next.equals(old)) changes.add(new Edit(config, old, next));
        Path dh = pack.root.resolve("config/DistantHorizons.toml");
        if (pack.loader.equals("neoforge") && Files.exists(dh, NOFOLLOW_LINKS)) {
            String toml = read(dh);
            String active = toml.replaceAll("(?m)^([ \\t]*rendererMode[ \\t]*=[ \\t]*)\"DISABLED\"", "$1\"DEFAULT\"");
            if (!active.equals(toml)) changes.add(new Edit(dh, toml, active));
        }
    }

    private static void replace(Path file, String text) throws IOException {
        var temp = Files.createTempFile(file.getParent(), ".ug-", ".tmp");
        try {
            Files.writeString(temp, text, StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }

    void activate() throws IOException {
        if (changes.isEmpty() && backups.isEmpty()) return;
        var saved = Files.createTempDirectory(pack.root, ".ug-backup-");
        System.out.println("Резервная копия — " + saved);
        var changed = new ArrayList<Edit>();
        var moved = new ArrayList<Path>();
        try {
            for (var edit : changes) {
                if (edit.before == null ? Files.exists(edit.file, NOFOLLOW_LINKS) : !read(edit.file).equals(edit.before))
                    throw new IOException("Настройки изменились. Закройте игру и TLauncher.");
                if (edit.before != null) Files.copy(edit.file, saved.resolve(edit.file.getFileName()));
                replace(edit.file, edit.after);
                changed.add(edit);
            }
            for (var backup : backups.entrySet()) {
                Path off = backup.getKey();
                if (!UngravitySetup.matches(off, backup.getValue()))
                    throw new IOException("Файл изменился во время установки " + off);
                Files.move(off, saved.resolve(off.getFileName()));
                moved.add(off);
            }
        } catch (IOException error) {
            for (Path off : moved.reversed()) {
                try { Files.move(saved.resolve(off.getFileName()), off); }
                catch (IOException rollback) { error.addSuppressed(rollback); }
            }
            for (Edit edit : changed.reversed()) {
                try {
                    if (edit.before == null) Files.delete(edit.file);
                    else replace(edit.file, edit.before);
                } catch (IOException rollback) { error.addSuppressed(rollback); }
            }
            throw error;
        }
    }

    static void run(String[] args) throws Exception {
        Path chosen = null;
        boolean offline = false;
        for (String arg : args) {
            if (arg.equals("--offline")) offline = true;
            else if (chosen == null && !arg.isBlank()) chosen = Path.of(arg).toAbsolutePath().normalize();
            else throw new IOException(HELP);
        }
        Pack pack = select(chosen);
        System.out.println("TL MODS  ·  " + pack);
        boolean dh = pack.loader.equals("neoforge");
        var entries = UngravitySetup.plan(pack.loader, dh);
        var activation = new TLauncher(pack, entries);
        UngravitySetup.install(pack.loader, pack.root, dh, offline, System.out::println, activation);
        System.out.println("Готово. В TLauncher выберите «" + pack.root.getFileName() + "» и запустите игру.");
        System.out.println("Включены гибридный рендер, небо по уровням и обзор Cubism. Для Cubism отключите внешний шейдерпак.");
    }

}
