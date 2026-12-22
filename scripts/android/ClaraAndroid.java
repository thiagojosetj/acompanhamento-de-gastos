import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class ClaraAndroid {
    static final String PORT = "tcp:18181";
    interface Bridge {
        String run(String... args) throws Exception;
    }
    interface LocalCheck { void verify() throws Exception; }
    static class SafeError extends IOException {
        private static final long serialVersionUID = 1L;
        SafeError(String message) { super(message); }
    }
    static void require(boolean condition, String message) throws IOException {
        if (!condition) throw new SafeError(message);
    }
    static String usb(Bridge adb) throws Exception {
        String serial = adb.run("-d", "get-serialno").trim();
        require(serial.matches("[A-Za-z0-9._-]+") && !serial.equalsIgnoreCase("unknown")
            && !serial.toLowerCase(Locale.ROOT).startsWith("emulator-")
            && !serial.toLowerCase(Locale.ROOT).startsWith("adb-")
            && !serial.toLowerCase(Locale.ROOT).contains("_adb-"), "Identidade USB invalida.");
        int count = 0;
        for (String line : adb.run("devices", "-l").split("\\R")) {
            if (line.isBlank() || line.startsWith("List of devices attached")) continue;
            String[] fields = line.trim().split("\\s+");
            // Reject any additional device, including network and emulator transports.
            require(++count == 1 && fields.length >= 2 && fields[1].equals("device")
                && fields[0].equals(serial),
                "Conecte somente um Android USB fisico autorizado.");
        }
        require(count == 1, "Android USB autorizado indisponivel.");
        return serial;
    }
    static String target(Bridge adb, String serial) throws Exception {
        String found = null;
        for (String line : adb.run("-s", serial, "reverse", "--list").split("\\R")) {
            if (line.isBlank()) continue;
            String[] f = line.trim().split("\\s+");
            require(f.length == 3, "Lista de vinculos ambigua.");
            if (f[1].equals(PORT)) {
                require(found == null, "Lista de vinculos ambigua.");
                found = f[2];
            }
        }
        return found;
    }
    static String connect(Bridge adb, LocalCheck check) throws Exception {
        check.verify();
        String serial = usb(adb);
        require(target(adb, serial) == null, "Porta USB ja vinculada.");
        require(usb(adb).equals(serial), "Dispositivo USB mudou.");
        try {
            adb.run("-s", serial, "reverse", "--no-rebind", PORT, PORT);
        } catch (Exception error) {
            throw new SafeError("Criacao incerta. Confira os vinculos manualmente; nenhuma remocao automatica.");
        }
        // Only a successful creation establishes ownership for cleanup.
        try {
            if (usb(adb).equals(serial) && PORT.equals(target(adb, serial))) return serial;
        } catch (Exception error) {
            throw new SafeError("Vinculo nao confirmado. Confira manualmente.");
        }
        throw new SafeError("Vinculo nao confirmado. Confira manualmente.");
    }
    static boolean disconnect(Bridge adb, String serial) {
        try {
            if (!usb(adb).equals(serial) || !PORT.equals(target(adb, serial))) return false;
            adb.run("-s", serial, "reverse", "--remove", PORT);
            return usb(adb).equals(serial) && target(adb, serial) == null;
        } catch (Exception error) { return false; }
    }
    static Path findAdb() throws IOException {
        List<Path> paths = new ArrayList<>();
        String local = System.getenv("LOCALAPPDATA"), home = System.getenv("ANDROID_HOME");
        if (local != null) paths.add(Path.of(local, "Android", "Sdk", "platform-tools", "adb.exe"));
        if (home != null) paths.add(Path.of(home, "platform-tools", "adb.exe"));
        for (Path path : paths)
            if (path.isAbsolute() && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                    && path.toRealPath().equals(path)) return path;
        throw new SafeError("ADB oficial nao encontrado no SDK padrao ou ANDROID_HOME.");
    }
    static String execute(Path executable, String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(executable.toString());
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command).directory(executable.getParent().toFile());
        builder.environment().keySet().removeIf(k -> {
            String key = k.toUpperCase(Locale.ROOT);
            return key.startsWith("ADB_") || key.startsWith("ANDROID_ADB_") || key.equals("ANDROID_SERIAL");
        });
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process process = builder.start();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<byte[]> output = executor.submit(() -> process.getInputStream().readNBytes(65537));
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new SafeError("ADB excedeu o tempo limite.");
            }
            byte[] bytes = output.get(2, TimeUnit.SECONDS);
            require(process.exitValue() == 0 && bytes.length <= 65536, "ADB recusou o comando.");
            return new String(bytes, StandardCharsets.UTF_8).trim();
        } finally { if (process.isAlive()) process.destroyForcibly(); }
    }
    static HttpURLConnection request(String path) throws Exception {
        HttpURLConnection c = (HttpURLConnection) URI.create("http://127.0.0.1:18181" + path)
            .toURL().openConnection(Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(5000);
        c.setReadTimeout(5000);
        return c;
    }
    static void verifyLocal() throws Exception {
        HttpURLConnection page = request("/");
        try {
            require(page.getResponseCode() == 200, "Diario local indisponivel.");
            String html = new String(page.getInputStream().readNBytes(32768), StandardCharsets.UTF_8);
            require(html.contains("id=\"login-form\"") && html.contains("Clara"), "Pagina local nao e Clara.");
        } finally { page.disconnect(); }
        HttpURLConnection api = request("/api/accounts");
        try { require(api.getResponseCode() == 401, "Protecao da API nao confirmada."); }
        finally { api.disconnect(); }
    }
    static class Session {
        final Bridge adb;
        final String serial;
        final AtomicBoolean cleaned = new AtomicBoolean();
        Session(Bridge adb, String serial) { this.adb = adb; this.serial = serial; }
        void verify(LocalCheck check) throws Exception {
            check.verify();
            require(usb(adb).equals(serial) && PORT.equals(target(adb, serial)), "Vinculo USB mudou.");
        }
        boolean cleanup() {
            return cleaned.compareAndSet(false, true) && disconnect(adb, serial);
        }
    }
    static String publicError(Exception error) {
        return error instanceof SafeError ? error.getMessage() : "Falha na ligacao USB.";
    }
    static int start(String[] args) {
        if (args.length != 0) return 1;
        Console console = System.console();
        if (console == null) { System.err.println("Abra em um console interativo."); return 1; }
        System.out.println("Ligacao USB temporaria do diario local ao Android. Use apenas aparelho autorizado.");
        try {
            if (!"SIM".equals(console.readLine("Digite SIM para conectar: "))) return 1;
            Path path = findAdb();
            Bridge adb = a -> execute(path, a);
            String serial = connect(adb, ClaraAndroid::verifyLocal);
            Session session = new Session(adb, serial);
            Thread hook = new Thread(() -> session.cleanup(), "clara-usb-cleanup");
            try { Runtime.getRuntime().addShutdownHook(hook); }
            catch (RuntimeException error) { session.cleanup(); throw error; }
            boolean success = true;
            try {
                System.out.println("No Chrome do Android, abra http://localhost:18181/");
                System.out.println("Mantenha o diario aberto. Pressione Enter para encerrar.");
                FutureTask<String> input = new FutureTask<>(() -> console.readLine());
                Thread.ofPlatform().daemon().start(input);
                long deadline = System.nanoTime() + TimeUnit.HOURS.toNanos(2);
                while (System.nanoTime() < deadline) {
                    try { input.get(5, TimeUnit.SECONDS); break; }
                    catch (TimeoutException timeout) { session.verify(ClaraAndroid::verifyLocal); }
                }
                input.cancel(true);
            } finally {
                if (!session.cleanup()) {
                    System.err.println("Vinculo nao removido por seguranca. Consulte docs/ANDROID_USB.md.");
                    success = false;
                } else System.out.println("Vinculo USB removido.");
                Runtime.getRuntime().removeShutdownHook(hook);
            }
            return success ? 0 : 1;
        } catch (Exception error) {
            System.err.println(publicError(error));
            return 1;
        }
    }
    public static void main(String[] args) { System.exit(start(args)); }
}
