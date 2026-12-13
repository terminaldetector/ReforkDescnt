import java.io.IOException;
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
    private static final Pattern ALTERNATIVE = Pattern.compile("^(iris|oculus|embeddium|rubidium|sodium)(?:[-_](?:[0-9]|mc[0-9]|forge|neoforge|fabric).*)?$");
    private final Set<String> renderers = new HashSet<>();
    private int optiFineFiles;

    void name(String raw) {
        var name = raw.toLowerCase(Locale.ROOT).replace('\\','/');
        name = name.substring(name.lastIndexOf('/') + 1);
        if (name.endsWith(".jar")) name = name.substring(0, name.length() - 4);
        if (OPTIFINE.matcher(name).matches()) renderers.add("optifine");
        var other = ALTERNATIVE.matcher(name);
        if (other.matches()) renderers.add(other.group(1));
    }

    void jar(Path file) throws IOException {
        var filename = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!filename.endsWith(".jar")) return;
        var stem = filename.substring(0, filename.length() - 4);
        if (OPTIFINE.matcher(stem).matches() || hasOptiFineTransformer(file)) {
            optiFineFiles++;
            renderers.add("optifine");
        }
        name(filename);
    }

    private static boolean hasOptiFineTransformer(Path path) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return false;
        try (var zip = new ZipFile(path.toFile())) {
            return zip.getEntry("optifine/OptiFineTransformationService.class") != null;
        } catch (ZipException invalid) {
            // Existing unrelated files may not be valid archives. Their integrity is outside this installer.
            return false;
        }
    }

    boolean check(String loader) throws IOException {
        if (!renderers.contains("optifine")) return false;
        if (!loader.equals("forge"))
            throw new IOException("В профиле активен OptiFine для Forge. Для NeoForge с Create выберите отдельную сборку без OptiFine.");
        if (optiFineFiles > 1)
            throw new IOException("В папке mods несколько копий OptiFine. Для запуска оставьте одну версию для Minecraft 1.21.1.");
        for (var renderer : renderers) {
            if (!renderer.equals("optifine"))
                throw new IOException("OptiFine конфликтует с " + renderer + ". Выберите отдельную сборку с одним рендерером.");
        }
        return true;
    }
}
