package com.terminaldetector.drmd.client.update;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** One-shot installer. This class also runs alone on the JRE after an explicit install request. */
public final class SolInstaller {
    static final Pattern FILE = Pattern.compile(
            "drmd-6dof-(1\\.1\\.36-stage-b\\.12\\.([0-9]{1,8})-(neoforge|forge)\\.([0-9]{1,8}))\\.jar");
    private static final String UPDATES = "ungravity-updates";
    private static boolean scheduled;

    private SolInstaller() {}

    public static synchronized void schedule(Path gameDir, Path installedJar, Path stagedJar, String sha256) throws IOException {
        if (scheduled) throw new IOException("An update is already scheduled");
        Path root = gameDir.toAbsolutePath().normalize();
        Path old = installedJar.toAbsolutePath(), next = stagedJar.toAbsolutePath();
        checkPaths(root, old, next);
        String previous = digest(old);
        if (!digest(next).equalsIgnoreCase(sha256)) throw new IOException("Update checksum mismatch");

        // Only the running mod supplies code. Do not put either mod JAR on the helper's class path.
        Path job = Files.createTempDirectory(root.resolve(UPDATES), "install-");
        String name = SolInstaller.class.getName();
        Path helper = job.resolve(name.replace('.', '/') + ".class");
        Files.createDirectories(helper.getParent());
        try (var in = SolInstaller.class.getResourceAsStream("SolInstaller.class")) {
            if (in == null) throw new IOException("Installer class unavailable");
            Files.copy(in, helper);
        }
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        if (!Files.isExecutable(java)) java = java.resolveSibling("java.exe");
        var run = new ProcessBuilder(java.toString(), "-Xms8m", "-Xmx48m", "-cp", ".", name,
                Long.toString(ProcessHandle.current().pid()), old.getFileName().toString(),
                next.getFileName().toString(), previous, sha256);
        run.directory(job.toFile()).redirectErrorStream(true).redirectOutput(job.resolve("install.log").toFile());
        run.environment().remove("JAVA_TOOL_OPTIONS");
        run.environment().remove("_JAVA_OPTIONS");
        run.environment().remove("JDK_JAVA_OPTIONS");
        Process helperProcess = run.start();
        try {
            // This runs on the update worker. Report success only after the isolated JVM
            // has resolved the parent process and can actually wait for Minecraft to exit.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            do {
                if (Files.isRegularFile(job.resolve("ready"), NOFOLLOW_LINKS)) {
                    scheduled = true;
                    return;
                }
            } while (!helperProcess.waitFor(50, TimeUnit.MILLISECONDS) && System.nanoTime() < deadline);
            throw new IOException("Installer failed to start. See " + job.resolve("install.log"));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Installer startup interrupted", interrupted);
        } finally {
            if (!scheduled) helperProcess.destroyForcibly();
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 5) throw new IOException("Missing update arguments");
        Path job = Path.of("").toAbsolutePath();
        if (!job.getFileName().toString().startsWith("install-") || !job.getParent().endsWith(UPDATES))
            throw new IOException("Invalid installer directory");
        var client = ProcessHandle.current().parent()
                .filter(p -> p.pid() == Long.parseLong(args[0]))
                .orElseThrow(() -> new IOException("Minecraft process unavailable"));
        System.out.println("Waiting for Minecraft to release its files.");
        var exit = client.onExit();
        Files.createFile(job.resolve("ready"));
        exit.join();
        Path root = job.getParent().getParent();
        install(root, root.resolve("mods").resolve(args[1]), root.resolve(UPDATES).resolve(args[2]), args[3], args[4]);
        System.out.println("Installed " + args[2]);
    }

    static void install(Path root, Path old, Path next, String previous, String sha256) throws IOException {
        checkPaths(root, old, next);
        if (!digest(old).equalsIgnoreCase(previous) || !digest(next).equalsIgnoreCase(sha256))
            throw new IOException("The installed or staged file changed after confirmation");
        Path backup = Files.createTempDirectory(root.resolve(UPDATES), "backup-").resolve(old.getFileName());
        Path target = old.resolveSibling(next.getFileName());
        // Both moves refuse to overwrite existing files. A failed second move restores the old JAR.
        Files.move(old, backup);
        try {
            Files.move(next, target);
        } catch (IOException failure) {
            try {
                Files.move(backup, old);
            } catch (IOException rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
        System.out.println("Backup " + backup);
    }

    private static void checkPaths(Path root, Path old, Path next) throws IOException {
        Path mods = root.resolve("mods"), staging = root.resolve(UPDATES);
        if (!mods.equals(old.getParent()) || !staging.equals(next.getParent())
                || !mods.equals(mods.toRealPath()) || !staging.equals(staging.toRealPath())
                || !Files.isRegularFile(old, NOFOLLOW_LINKS) || !Files.isRegularFile(next, NOFOLLOW_LINKS))
            throw new IOException("Unsafe update paths");
        var a = FILE.matcher(old.getFileName().toString());
        var b = FILE.matcher(next.getFileName().toString());
        if (!a.matches() || !b.matches() || !a.group(3).equals(b.group(3)))
            throw new IOException("Expected matching Ungravity mod files");
        int stage = Integer.compare(Integer.parseInt(b.group(2)), Integer.parseInt(a.group(2)));
        if (stage < 0 || (stage == 0 && Integer.parseInt(b.group(4)) <= Integer.parseInt(a.group(4))))
            throw new IOException("Expected a newer release");
        if (!Files.notExists(mods.resolve(next.getFileName()), NOFOLLOW_LINKS))
            throw new IOException("Target JAR already present");
        try (var jars = Files.newDirectoryStream(mods, "drmd-6dof-*.jar")) {
            for (Path jar : jars) if (!jar.equals(old)) throw new IOException("Multiple Ungravity JARs");
        }
    }

    static String digest(Path file) throws IOException {
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        try (var in = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[65536];
            int total = 0;
            for (int n; (n = in.read(buffer)) != -1;) {
                if ((total += n) > 32 * 1024 * 1024) throw new IOException("Oversized JAR");
                sha.update(buffer, 0, n);
            }
        }
        try (var jar = new JarFile(file.toFile(), false)) {
            if (jar.getEntry("com/terminaldetector/drmd/DescentMod.class") == null)
                throw new IOException("Not an Ungravity JAR");
        }
        return HexFormat.of().formatHex(sha.digest());
    }
}
