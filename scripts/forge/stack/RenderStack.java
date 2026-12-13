import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import java.util.zip.ZipException;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Read-only preflight. Never load code from the user's mods or change another mod's state. */
final class RenderStack {
    static final String NOTICE = "Обнаружен OptiFine. Для Minecraft 1.21.1 автор указывает HD U J1 и Forge 52.0.16. "
            + "Комплект Ungravity рассчитан на Forge 52.1.2. Первый запуск лучше выполнить без внешнего шейдерпака.";
    private static final Pattern OPTIFINE = Pattern.compile("^(?:preview_)?optifine(?:[ _-]+(?:hd|[0-9]).*)?$");
    private static final Pattern GAME = Pattern.compile("^(?:preview_)?optifine[ _-]+([0-9]+\\.[0-9]+(?:\\.[0-9]+)?)(?:[ _-]+hd|$)");
    private static final Pattern ALTERNATIVE = Pattern.compile("^(iris|oculus|embeddium|rubidium|sodium)(?:[-_](?:[0-9]|mc[0-9]|forge|neoforge|fabric).*)?$");
    private static final Pattern MODS = Pattern.compile("\\[\\[\\s*mods\\s*]]\\s*(?:#.*)?");
    private static final Pattern ID = Pattern.compile("modId\\s*=\\s*([\"'])([a-z0-9_]+)\\1\\s*(?:#.*)?");
    private static final Set<String> IDS = Set.of("optifine","iris","oculus","embeddium","rubidium","sodium");
    private final Set<String> renderers = new HashSet<>();
    private final Set<String> libraries = new HashSet<>();
    private int optiFineFiles;
    private String wrongGame;

    void library(String version) {
        libraries.add(version.toLowerCase(Locale.ROOT));
        name("OptiFine_" + version);
        renderers.add("optifine");
    }

    // A TL catalog entry can describe an existing JAR or launcher library. It is not a third copy.
    void name(String raw) {
        var name = raw.toLowerCase(Locale.ROOT).replace('\\','/');
        name = name.substring(name.lastIndexOf('/') + 1);
        if (name.endsWith(".jar")) name = name.substring(0, name.length() - 4);
        if (OPTIFINE.matcher(name).matches()) {
            renderers.add("optifine");
            var game = GAME.matcher(name);
            if (game.find() && !game.group(1).equals("1.21.1")) wrongGame = game.group(1);
        }
        var other = ALTERNATIVE.matcher(name);
        if (other.matches()) renderers.add(other.group(1));
    }

    void jar(Path file) throws IOException {
        var filename = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!filename.endsWith(".jar")) return;
        var stem = filename.substring(0, filename.length() - 4);
        var ids = declaredMods(file);
        if (OPTIFINE.matcher(stem).matches() || ids.contains("optifine")) optiFineFiles++;
        renderers.addAll(ids);
        name(filename);
    }

    private static String metadata(ZipFile zip, String name) throws IOException {
        var entry = zip.getEntry(name);
        if (entry == null || entry.getSize() < 0 || entry.getSize() > 131072) return "";
        try (var input = zip.getInputStream(entry)) {
            return new String(input.readNBytes((int)entry.getSize()), StandardCharsets.UTF_8);
        }
    }

    private static Set<String> declaredMods(Path path) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return Set.of();
        var ids = new HashSet<String>();
        try (var zip = new ZipFile(path.toFile())) {
            if (zip.getEntry("optifine/OptiFineTransformationService.class") != null) ids.add("optifine");
            // Only the mod's own id counts. Dependencies and optional integrations are common.
            for (var descriptor : new String[]{"META-INF/mods.toml", "META-INF/neoforge.mods.toml"}) {
                boolean inMods = false;
                for (var line : metadata(zip, descriptor).split("\\R")) {
                    var text = line.strip();
                    if (text.startsWith("[")) inMods = MODS.matcher(text).matches();
                    if (!inMods) continue;
                    var id = ID.matcher(text);
                    if (id.matches()) {
                        if (IDS.contains(id.group(2))) ids.add(id.group(2));
                        inMods = false;
                    }
                }
            }
            var fabric = metadata(zip, "fabric.mod.json");
            if (!fabric.isBlank()) {
                var root = JsonParser.parseString(fabric);
                var id = root.isJsonObject() ? root.getAsJsonObject().get("id") : null;
                if (id != null && id.isJsonPrimitive() && IDS.contains(id.getAsString())) ids.add(id.getAsString());
            }
        } catch (ZipException | JsonParseException invalid) {
            // Existing unrelated files may not be valid archives. Their integrity is outside this installer.
        }
        return ids;
    }

    boolean check(String loader) throws IOException {
        if (!renderers.contains("optifine")) return false;
        if (!loader.equals("forge"))
            throw new IOException("В профиле активен OptiFine для Forge. Для NeoForge с Create выберите отдельную сборку без OptiFine.");
        if (wrongGame != null)
            throw new IOException("Обнаружен OptiFine для Minecraft " + wrongGame + ". Выберите OptiFine для Minecraft 1.21.1.");
        if (optiFineFiles + libraries.size() > 1)
            throw new IOException("В профиле несколько копий OptiFine. Оставьте одну версию в лаунчере или в папке mods.");
        for (var renderer : renderers) {
            if (!renderer.equals("optifine"))
                throw new IOException("OptiFine конфликтует с " + renderer + ". Выберите отдельную сборку с одним рендерером.");
        }
        return true;
    }
}
