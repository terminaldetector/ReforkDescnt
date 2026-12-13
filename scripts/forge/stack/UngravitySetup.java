import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.*;
import java.time.Duration;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Standalone installer. The game never invokes this program or downloads dependencies. */
public final class UngravitySetup {
    record Entry(String group, String name, String sha, String url) {
        boolean bundled() { return url.equals("-"); }
    }
    private static final String USAGE =
        "java -jar Ungravity-Setup.jar forge|neoforge <папка игры> [--dh] [--offline]";
    private static final String CONFIG = "config/bettercubicchunks.json";
    private static final long LIMIT = 96L * 1024 * 1024;
    private static final HexFormat HEX = HexFormat.of();

    static InputStream resource(String name) throws IOException {
        var stream = UngravitySetup.class.getResourceAsStream("/stack/" + name);
        if (stream == null) throw new IOException("Повреждён установщик. Нет файла " + name);
        return stream;
    }

    static List<Entry> plan(String loader, boolean dh) throws IOException {
        if (!Set.of("forge", "neoforge").contains(loader) || (dh && loader.equals("forge")))
            throw new IOException("Distant Horizons Cubic доступен только в варианте NeoForge.");
        var result = new ArrayList<Entry>();
        try (var reader = new BufferedReader(new InputStreamReader(resource("index.tsv"), java.nio.charset.StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                var row = line.split("\\t");
                if (row[0].equals(loader) || row[0].equals("both") || (dh && row[0].equals("dh")))
                    result.add(new Entry(row[0], row[1], row[2], row[3]));
            }
        }
        return result;
    }

    static String sha(Path file) throws IOException {
        try {
            var md = MessageDigest.getInstance("SHA-256");
            try (var in = new DigestInputStream(Files.newInputStream(file), md)) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            return HEX.formatHex(md.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static boolean matches(Path file, Entry entry) throws IOException {
        return Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) <= LIMIT && entry.sha.equals(sha(file));
    }

    static boolean nonempty(Path dir) throws IOException {
        if (!Files.exists(dir, NOFOLLOW_LINKS)) return false;
        if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) return true;
        try (var contents = Files.list(dir)) { return contents.findAny().isPresent(); }
    }

    static boolean checkProfile(Path root, List<Entry> entries, TLauncher activation, String loader) throws IOException {
        if (root.getParent() == null || Set.of("mods","config","saves").contains(root.getFileName().toString().toLowerCase(Locale.ROOT)))
            throw new IOException("Выберите корень профиля Minecraft, где находятся папки mods и config.");
        for (var dir : List.of("mods","mods/ungravity","config")) {
            Path path = root.resolve(dir);
            if (Files.exists(path, NOFOLLOW_LINKS) && !Files.isDirectory(path, NOFOLLOW_LINKS))
                throw new IOException("Ожидалась обычная папка " + path);
        }
        Path config = root.resolve(CONFIG);
        if (Files.exists(config, NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(config, NOFOLLOW_LINKS) || Files.size(config) > 65536 ||
                    !Files.readString(config).lines().anyMatch(line ->
                        line.trim().matches("\"positionPacking\"\\s*:\\s*\"HUGE\"\\s*,?")))
                throw new IOException("Профиль уже имеет другую настройку высоты. Выберите новый профиль для HUGE.");
        } else if (nonempty(root.resolve("saves")) || nonempty(root.resolve("world")) || Files.exists(root.resolve("server.properties"))) {
            throw new IOException("Здесь есть сохранения или настройки сервера. Для нового мира HUGE выберите чистую папку.");
        }
        var names = new HashSet<Path>();
        for (var e : entries) {
            Path path = root.resolve(e.name).normalize();
            if (!path.startsWith(root) || !names.add(path)) throw new IOException("Ошибка пакета " + e.name);
            if (!path.equals(config) && Files.exists(path, NOFOLLOW_LINKS) && !matches(path, e))
                throw new IOException("Не буду заменять существующий файл " + path);
        }
        var renderers = new RenderStack();
        if (activation != null) activation.inspectRenderers(renderers);
        for (String child : List.of("mods", "mods/ungravity")) {
            Path dir = root.resolve(child);
            if (!Files.isDirectory(dir)) continue;
            try (var paths = Files.list(dir)) {
                for (var path : paths.toList()) {
                    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (names.contains(path) || !name.endsWith(".jar")) continue;
                    if (activation != null && activation.verifiedPrevious(path)) continue;
                    if (child.equals("mods")) renderers.jar(path);
                    if (Stream.of("drmd-", "ungravity", "bettercubicchunks", "distanthorizons", "create-")
                              .anyMatch(name::startsWith))
                        throw new IOException("Конфликт версий. Выберите другой профиль или уберите из него " + path.getFileName());
                }
            }
        }
        return renderers.check(loader);
    }

    private static HttpClient client() {
        var builder = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20));
        String proxy = System.getenv("HTTPS_PROXY");
        if (proxy != null && !proxy.isBlank() && System.getProperty("https.proxyHost") == null) {
            var uri = URI.create(proxy);
            if ("http".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null)
                builder.proxy(ProxySelector.of(new InetSocketAddress(uri.getHost(), uri.getPort() < 0 ? 80 : uri.getPort())));
        }
        return builder.build();
    }

    private static void fetch(Entry e, Path target, Consumer<String> status) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(e.url)).timeout(Duration.ofMinutes(3))
                .header("User-Agent","Ungravity-Sol-Setup/1 Minecraft-1.21.1").build();
        try (var http = client()) {
            for (int i = 1; i <= 3; i++) {
                status.accept("Загрузка с " + request.uri().getHost() + "  ·  " + target.getFileName() + "  (" + i + "/3)");
                try {
                    var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
                    try (var input = response.body()) {
                        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
                        try (var output = Files.newOutputStream(target, CREATE_NEW)) {
                            byte[] buffer = new byte[65536];
                            long total = 0, nextUpdate = 1024 * 1024;
                            for (int n; (n = input.read(buffer)) >= 0;) {
                                if ((total += n) > LIMIT) throw new IOException("Превышен размер загрузки");
                                output.write(buffer, 0, n);
                                if (total >= nextUpdate) {
                                    status.accept("Получено " + total / (1024 * 1024) + " МиБ  ·  " + target.getFileName());
                                    nextUpdate += 1024 * 1024;
                                }
                            }
                        }
                    }
                    if (!matches(target, e)) throw new IOException("Ошибка SHA-256");
                    return;
                } catch (IOException failure) {
                    Files.deleteIfExists(target);
                    if (i == 3) throw new IOException("Не удалось получить " + target.getFileName() +
                        " с " + request.uri().getHost() + ". " + failure.getMessage(), failure);
                    Thread.sleep(700L * i);
                }
            }
        }
    }

    static void prepare(Entry e, Path target, boolean offline, Consumer<String> status) throws IOException, InterruptedException {
        Files.createDirectories(target.getParent());
        if (e.bundled()) {
            try (var stream = resource(e.name)) { Files.copy(stream, target); }
        } else {
            var cache = Path.of(System.getProperty("user.home"), ".ungravity", "downloads", e.sha);
            if (matches(cache, e)) {
                status.accept("Из кэша  ·  " + target.getFileName());
                Files.copy(cache, target);
            } else {
                if (offline) throw new IOException("Нет проверенной копии " + target.getFileName() + " в кэше.");
                fetch(e, target, status);
                try {
                    Files.createDirectories(cache.getParent());
                    Path temp = Files.createTempFile(cache.getParent(), "download", ".part");
                    try {
                        Files.copy(target, temp, StandardCopyOption.REPLACE_EXISTING);
                        Files.move(temp, cache, StandardCopyOption.REPLACE_EXISTING);
                    } finally { Files.deleteIfExists(temp); }
                } catch (IOException cacheError) {
                    status.accept("Кэш недоступен, продолжаю установку.");
                }
            }
        }
        if (!matches(target, e)) throw new IOException("Ошибка SHA-256 для " + e.name);
    }

    static void install(String loader, Path folder, boolean dh, boolean offline, Consumer<String> status)
            throws IOException, InterruptedException {
        install(loader, folder, dh, offline, status, null);
    }

    static void install(String loader, Path folder, boolean dh, boolean offline, Consumer<String> status,
                        TLauncher activation) throws IOException, InterruptedException {
        var entries = plan(loader, dh);
        Path root = folder.toAbsolutePath().normalize();
        checkProfile(root, entries, activation, loader);
        Files.createDirectories(root);
        Path staging = Files.createTempDirectory(root, ".ug-setup-");
        var pending = new ArrayList<Entry>();
        var added = new ArrayList<Entry>();
        try {
            for (var e : entries) {
                if (!Files.exists(root.resolve(e.name), NOFOLLOW_LINKS)) {
                    status.accept("Подготовка  ·  " + e.name);
                    var disabled = root.resolve(e.name + ".deactivation");
                    if (activation != null && e.name.endsWith(".jar") && matches(disabled, e)) {
                        var target = staging.resolve(e.name);
                        Files.createDirectories(target.getParent());
                        Files.copy(disabled, target);
                        if (!matches(target, e)) throw new IOException("Ошибка SHA-256 для " + e.name);
                    } else prepare(e, staging.resolve(e.name), offline, status);
                    pending.add(e);
                }
            }
            boolean optiFine = checkProfile(root, entries, activation, loader);
            for (var e : pending) {
                var to = root.resolve(e.name);
                Files.createDirectories(to.getParent());
                Files.move(staging.resolve(e.name), to);
                added.add(e);
            }
            if (activation != null) activation.activate();
            if (optiFine) status.accept(RenderStack.NOTICE);
            status.accept("Установлено файлов " + added.size() + ". Проверено " + entries.size() + ".");
        } catch (IOException | RuntimeException failure) {
            for (var e : added.reversed()) {
                var path = root.resolve(e.name);
                try { if (matches(path, e)) Files.delete(path); }
                catch (IOException rollback) { failure.addSuppressed(rollback); }
            }
            throw failure;
        } finally {
            try (var files = Files.walk(staging)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static void showWindow() {
        JFrame frame = new JFrame("Ungravity Sol  ·  Minecraft 1.21.1");
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(22, 26, 20, 26));
        JLabel title = new JLabel("Установка Ungravity Sol");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 23f));
        var neo = new JRadioButton("NeoForge 21.1.219   ·   Ungravity + Better Cubic Chunks + Create", true);
        var forge = new JRadioButton("Forge 52.1.2   ·   Ungravity + Better Cubic Chunks + адаптеры");
        var options = new ButtonGroup();
        options.add(neo);
        options.add(forge);
        var dh = new JCheckBox("Добавить Distant Horizons Cubic для NeoForge", true);
        neo.addItemListener(ev -> {
            if (neo.isSelected()) {
                dh.setSelected(Boolean.TRUE.equals(dh.getClientProperty("preference")));
            } else {
                dh.putClientProperty("preference", dh.isSelected());
                dh.setSelected(false);
            }
            dh.setEnabled(neo.isSelected());
        });
        var path = new JTextField(33);
        var browse = new JButton("Обзор…");
        var folders = new JPanel(new BorderLayout(8, 0));
        folders.add(path);
        folders.add(browse, BorderLayout.EAST);
        var status = new JTextArea("При первом запуске понадобится интернет. Закройте игру.", 2, 48);
        status.setWrapStyleWord(true);
        status.setLineWrap(true);
        status.setEditable(false);
        status.setOpaque(false);
        status.setFont(neo.getFont().deriveFont(Font.PLAIN));
        var install = new JButton("Установить");
        install.setFont(install.getFont().deriveFont(Font.BOLD, 16f));
        install.setMargin(new Insets(7,20,7,20));
        var progress = new JProgressBar();
        progress.setPreferredSize(new Dimension(520,5));
        for (JComponent c : List.of(title, new JLabel("Minecraft Java 1.21.1   /   Java 21   /   Выберите установленный загрузчик"),
                neo, forge, dh, new JSeparator(), new JLabel("Папка профиля Minecraft для мира HUGE"), folders,
                new JLabel("Выберите папку игры. Подпапки mods и config создадутся автоматически."),
                new JSeparator(), status, progress, install)) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            if (c == folders || c == progress || c instanceof JSeparator)
                c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            panel.add(c);
            panel.add(Box.createVerticalStrut(c == title || c == dh || c == folders ? 12 : 7));
        }
        browse.addActionListener(ev -> {
            var picker = new JFileChooser();
            picker.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            picker.setDialogTitle("Выбор папки профиля");
            if (!path.getText().isBlank()) picker.setCurrentDirectory(new File(path.getText()));
            if (picker.showDialog(frame,"Выбрать") == JFileChooser.APPROVE_OPTION)
                path.setText(picker.getSelectedFile().getAbsolutePath());
        });
        install.addActionListener(ev -> {
            if (path.getText().isBlank()) { browse.doClick(); if (path.getText().isBlank()) return; }
            String loader = neo.isSelected() ? "neoforge" : "forge";
            boolean includeDh = dh.isEnabled() && dh.isSelected();
            String folder = path.getText().strip();
            var controls = List.of(neo, forge, dh, path, browse, install);
            controls.forEach(c -> c.setEnabled(false));
            frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            progress.setIndeterminate(true);
            new SwingWorker<Void,String>() {
                @Override protected Void doInBackground() throws Exception {
                    install(loader, Path.of(folder), includeDh, false, this::publish);
                    return null;
                }
                @Override protected void process(List<String> messages) {
                    status.setText(messages.getLast());
                    if (messages.contains(RenderStack.NOTICE))
                        JOptionPane.showMessageDialog(frame, RenderStack.NOTICE, "OptiFine", JOptionPane.INFORMATION_MESSAGE);
                }
                @Override protected void done() {
                    frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
                    controls.forEach(c -> c.setEnabled(true));
                    dh.setEnabled(neo.isSelected());
                    progress.setIndeterminate(false);
                    try {
                        get();
                        progress.setValue(100);
                        status.setText("Готово. Запустите " + (neo.isSelected() ? "NeoForge 21.1.219" : "Forge 52.1.2") +
                            " в выбранном профиле. Для нового мира выберите Континуум → Realism.");
                    } catch (Exception ex) {
                        progress.setValue(0);
                        String reason = ex.getCause() != null ? ex.getCause().getMessage() : ex.toString();
                        status.setText("Установка остановлена.");
                        JOptionPane.showMessageDialog(frame, reason, "Ungravity Sol", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }.execute();
        });
        frame.setContentPane(panel);
        frame.pack();
        frame.setMinimumSize(frame.getSize());
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    public static void main(String[] args) {
        System.setProperty("java.net.useSystemProxies", "true");
        if (args.length == 0 && !GraphicsEnvironment.isHeadless()) {
            SwingUtilities.invokeLater(UngravitySetup::showWindow);
            return;
        }
        if (args.length == 1 && args[0].equals("--help")) { System.out.println(USAGE); return; }
        try {
            if (args.length > 0 && args[0].equals("--tlauncher")) {
                TLauncher.run(Arrays.copyOfRange(args, 1, args.length));
                return;
            }
            if (args.length < 2 || args[1].isBlank() || !Set.of("forge", "neoforge").contains(args[0])
                    || Arrays.stream(args).skip(2).anyMatch(a -> !a.equals("--dh") && !a.equals("--offline")))
                throw new IOException(USAGE);
            var flags = Arrays.asList(args);
            install(args[0], Path.of(args[1]), flags.contains("--dh"), flags.contains("--offline"), System.out::println);
        } catch (Exception ex) {
            System.err.println("Ошибка установки. " + ex);
            System.exit(1);
        }
    }
}
