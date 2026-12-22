import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.UUID;
import java.util.function.Function;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

class ClaraPreview {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern APP_READY = Pattern.compile("Tomcat started on port (\\d+)");
    private static final Pattern DB_READY = Pattern.compile("database system is ready to accept connections");
    private Path temporary;
    private Path temporaryParent;
    private Object temporaryKey;
    private Path ownershipMarker;
    private Path pgCtl;
    private String trustedPath;
    private Path data;
    private Process initialization;
    private boolean initialized;
    private final java.util.Set<ProcessHandle> initialChildren = new java.util.HashSet<>();
    private volatile String stage = "validacao do pacote";
    private Process database;
    private Process application;
    private volatile boolean cleaned;
    private volatile boolean cleanupFailed;

    public static void main(String[] args) {
        var preview = new ClaraPreview();
        Runtime.getRuntime().addShutdownHook(new Thread(preview::close));
        boolean failed = false;
        try {
            preview.run(args);
        } catch (Exception error) {
            if (!preview.cleaned) {
                failed = true;
                System.err.println("Falha na etapa " + preview.stage + " (" + error.getClass().getSimpleName() + ").");
            }
        } finally {
            preview.close();
        }
        if (failed || preview.cleanupFailed) System.exit(1);
    }

    static final class SandboxSettings {
        private final String item, id, secret;
        private SandboxSettings(String item, String id, String secret) {
            this.item = item;
            this.id = id;
            this.secret = secret;
        }
        @Override public String toString() { return "SandboxSettings[redacted]"; }
    }

    static SandboxSettings sandboxSettings(String item, String id, String secret) {
        if (!item.matches("[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}")
                || !id.matches("[a-zA-Z0-9._~+/=-]{1,512}")
                || !secret.matches("[a-zA-Z0-9._~+/=-]{1,512}")) throw new IllegalArgumentException();
        return new SandboxSettings(UUID.fromString(item).toString(), id, secret);
    }

    private static String readField(Function<String, char[]> read, String prompt) {
        var value = read.apply(prompt);
        if (value == null) throw new IllegalArgumentException();
        try {
            if (value.length == 0 || value.length > 512) throw new IllegalArgumentException();
            return new String(value);
        } finally {
            Arrays.fill(value, '\0');
        }
    }

    static SandboxSettings readSettings(Function<String, char[]> read) {
        return sandboxSettings(readField(read, "Item ID ficticio: "), readField(read, "Client ID: "),
                readField(read, "Client secret: "));
    }

    private static SandboxSettings promptSandbox() {
        var console = System.console();
        if (console == null) throw new IllegalStateException();
        console.printf("Use uma aplicacao Pluggy isolada, so com itens ficticios.%n");
        console.printf("Nunca digite senha de banco ou chave de producao. As entradas ficam ocultas.%n");
        console.printf("A consulta no painel envia pedidos ao provedor. Revogar na Clara encerra so a leitura local.%n");
        if (!"TESTE".equals(console.readLine("Para continuar, digite TESTE: "))) throw new IllegalArgumentException();
        return readSettings(console::readPassword);
    }

    static Map<String, String> bankEnvironment(String owner, SandboxSettings settings) {
        if (settings == null) return Map.of("CLARA_SANDBOX_ENABLED", "true", "CLARA_SANDBOX_OWNER", owner,
                "SPRING_PROFILES_ACTIVE", "sandbox-demo");
        return Map.of("CLARA_SANDBOX_ENABLED", "true", "CLARA_SANDBOX_OWNER", owner,
                "CLARA_SANDBOX_ITEM_ID", settings.item, "CLARA_SANDBOX_CLIENT_ID", settings.id,
                "CLARA_SANDBOX_CLIENT_SECRET", settings.secret);
    }

    private void run(String[] args) throws Exception {
        boolean android = args.length == 1 && args[0].equals("--android-usb");
        boolean sandbox = args.length == 1 && args[0].equals("--pluggy-sandbox");
        boolean noBrowser = android || args.length == 1 && args[0].equals("--no-browser");
        if (args.length != 0 && !noBrowser && !sandbox) throw new IllegalArgumentException();
        if (!System.getProperty("os.name").startsWith("Windows") || Runtime.version().feature() != 21) {
            throw new IllegalStateException("Windows e JDK 21 necessarios");
        }
        System.out.println("CLARA | PREVIA DESCARTAVEL");
        System.out.println("Use exclusivamente dados ficticios. O diario desta previa e temporario.");
        System.out.println("Feche a previa com Enter nesta janela para encerrar e apagar os dados.");
        var root = Path.of("").toRealPath();
        required(root, "ClaraPreview.java");
        required(root, "Abrir-Clara.cmd");
        var app = required(root, "app.jar");
        var postgres = required(root, "pg/bin/postgres.exe");
        var initdb = required(root, "pg/bin/initdb.exe");
        pgCtl = required(root, "pg/bin/pg_ctl.exe");
        var javaExe = Path.of(System.getProperty("java.home"), "bin", "java.exe").toRealPath();
        var system = Path.of(System.getenv("SystemRoot")).toRealPath();
        trustedPath = String.join(";", postgres.getParent().toString(), javaExe.getParent().toString(),
                system.resolve("System32").toString(), system.toString());
        var dbUser = "clara_" + token(12).replace("-", "a").replace("_", "b").toLowerCase(java.util.Locale.ROOT);
        var dbPassword = token(32);
        var username = "previa-" + token(8);
        var password = token(24);
        stage = "confirmacao do sandbox em terminal interativo";
        var settings = sandbox ? promptSandbox() : null;
        stage = "preparacao da previa";
        int dbPort = freePort();
        synchronized (this) {
            ensureOpen();
            temporaryParent = Path.of(System.getProperty("java.io.tmpdir")).toRealPath();
            temporary = Files.createTempDirectory(temporaryParent, "clara-previa-");
            temporaryKey = Files.readAttributes(temporary, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).fileKey();
            // Windows may not supply a fileKey. An unrelated replacement must never qualify for cleanup.
            ownershipMarker = Files.createFile(temporary.resolve(".clara-" + token(24)));
            data = temporary.resolve("pgdata");
            var passwordFile = temporary.resolve("initial-password");
            Files.writeString(passwordFile, dbPassword + "\n", StandardCharsets.US_ASCII);
            stage = "criacao do banco";
            System.out.println("Criando banco descartavel...");
            initialization = builder(List.of(initdb.toString(), "-D", data.toString(), "-U", dbUser,
                    "-A", "scram-sha-256", "--pwfile=" + passwordFile, "--encoding=UTF8", "--locale=C"), Map.of())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        }
        var stopInput = new Thread(() -> {
            var reader = new Scanner(System.in, StandardCharsets.UTF_8);
            if (reader.hasNextLine()) reader.nextLine();
            close();
        });
        stopInput.setDaemon(true);
        stopInput.start();

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        while (initialization.isAlive() && System.nanoTime() < deadline) {
            synchronized (this) {
                ensureOpen();
                initialization.descendants().forEach(initialChildren::add);
            }
            initialization.waitFor(100, TimeUnit.MILLISECONDS);
        }
        synchronized (this) {
            ensureOpen();
            if (initialization.isAlive() || initialization.exitValue() != 0
                    || initialChildren.stream().anyMatch(ProcessHandle::isAlive))
                throw new IllegalStateException("Inicializacao nao confirmada");
            initialized = true;
            Files.deleteIfExists(temporary.resolve("initial-password"));
        }

        stage = "inicializacao do PostgreSQL";
        var dbStarted = new CompletableFuture<String>();
        synchronized (this) {
            ensureOpen();
            database = launch(List.of(postgres.toString(), "-D", data.toString(), "-h", "127.0.0.1",
                    "-p", Integer.toString(dbPort), "-c", "log_min_error_statement=panic"), Map.of(), dbStarted, DB_READY);
        }
        dbStarted.get(45, TimeUnit.SECONDS);
        stage = "inicializacao da Clara";
        var appStarted = new CompletableFuture<String>();
        var env = new HashMap<>(Map.of("DB_URL", "jdbc:postgresql://127.0.0.1:" + dbPort + "/postgres",
                "DB_USERNAME", dbUser, "DB_PASSWORD", dbPassword,
                "APP_USERNAME", username, "APP_PASSWORD", password));
        env.putAll(bankEnvironment(username, settings));
        settings = null;
        System.out.println("Iniciando Clara...");
        synchronized (this) {
            ensureOpen();
            application = launch(List.of(javaExe.toString(), "-Xmx384m", "-XX:-UsePerfData",
                    "-Djava.io.tmpdir=" + temporary, "-jar", app.toString(),
                    "--server.address=127.0.0.1", "--server.port=0",
                    "--spring.config.location=classpath:/application.properties"), env, appStarted, APP_READY);
            env.clear();
        }
        int port = Integer.parseInt(appStarted.get(120, TimeUnit.SECONDS));
        var url = URI.create("http://127.0.0.1:" + port + "/");
        synchronized (this) {
            ensureOpen();
            stage = "sessao local";
            System.out.println();
            System.out.println("Endereco: " + url);
            if (android) {
                System.out.println("ANDROID USB | A Clara nao executa ADB. Use somente dados ficticios.");
                System.out.println("No terminal da pasta platform-tools, confira se ha um unico Android autorizado:");
                System.out.println("  .\\adb.exe devices -l");
                System.out.println("  .\\adb.exe -d get-serialno");
                System.out.println("  .\\adb.exe -d reverse --list");
                System.out.println("Pare se ja houver um vinculo tcp:18181. Para criar nesta sessao:");
                System.out.println("  .\\adb.exe -d reverse --no-rebind tcp:18181 tcp:" + port);
                System.out.println("Somente em caso de sucesso, abra http://localhost:18181/ no Chrome do Android.");
                System.out.println("Para sair, encerre a sessao no celular e confira novamente o aparelho e os vinculos.");
                System.out.println("Se for o mesmo aparelho e vinculo, remova antes de fechar esta previa:");
                System.out.println("  .\\adb.exe -d reverse --remove tcp:18181");
                System.out.println("Desative a depuracao USB e desconecte o cabo.");
            }
            System.out.println("Usuario : " + username);
            System.out.println("Senha   : " + password);
            System.out.println(android ? "Apos remover o vinculo, pressione Enter aqui."
                    : "Abra o endereco no navegador. Ao terminar, pressione Enter aqui.");
        }
        if (!noBrowser && !cleaned && Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            try {
                Desktop.getDesktop().browse(url);
            } catch (Exception ignored) {
                // The displayed local URL remains available to the user.
            }
        }
        application.waitFor();
        if (!cleaned) throw new IllegalStateException("Aplicacao encerrou durante a sessao");
    }

    private void ensureOpen() {
        if (cleaned) throw new IllegalStateException("Previa encerrada");
    }
    private static Path required(Path root, String relative) throws Exception {
        var path = root.resolve(relative);
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || !path.toRealPath().equals(path))
            throw new IllegalStateException("Arquivo esperado ausente");
        return path;
    }

    private static String token(int bytes) {
        byte[] random = new byte[bytes];
        RANDOM.nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private static int freePort() throws Exception {
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        }
    }

    private ProcessBuilder builder(List<String> command, Map<String, String> additions) {
        var builder = new ProcessBuilder(command).directory(temporary.toFile());
        var env = builder.environment();
        env.keySet().removeIf(key -> !List.of("SYSTEMROOT", "WINDIR", "PATHEXT", "COMSPEC",
                "TEMP", "TMP", "USERPROFILE", "LOCALAPPDATA", "APPDATA", "PROGRAMDATA",
                "HOMEDRIVE", "HOMEPATH", "PROGRAMFILES", "PROGRAMFILES(X86)").contains(key.toUpperCase(java.util.Locale.ROOT)));
        env.put("PATH", trustedPath);
        env.put("TEMP", temporary.toString());
        env.put("TMP", temporary.toString());
        env.putAll(additions);
        builder.redirectErrorStream(true);
        return builder;
    }

    private void command(List<String> args, int seconds) throws Exception {
        var process = builder(args, Map.of()).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (!process.waitFor(seconds, TimeUnit.SECONDS) || process.exitValue() != 0)
                throw new IllegalStateException("Falha em comando da previa");
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                if (!process.waitFor(5, TimeUnit.SECONDS)) throw new IllegalStateException("Processo ainda ativo");
            }
        }
    }

    private Process launch(List<String> args, Map<String, String> env,
                           CompletableFuture<String> ready, Pattern signal) throws Exception {
        var process = builder(args, env).start();
        var reader = new Thread(() -> {
            try (var lines = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = lines.readLine()) != null) {
                    var match = signal.matcher(line);
                    if (match.find()) ready.complete(match.groupCount() > 0 ? match.group(1) : "");
                }
            } catch (Exception ignored) {
                // Raw output can contain credentials and is deliberately discarded.
            } finally {
                ready.completeExceptionally(new IllegalStateException("Processo encerrado"));
            }
        });
        reader.setDaemon(true);
        reader.start();
        process.getOutputStream().close();
        return process;
    }

    private synchronized void close() {
        if (cleaned) return;
        cleaned = true;
        boolean initStopped = initialization == null;
        if (initialization != null) {
            try {
                initialization.descendants().forEach(initialChildren::add);
                if (initialization.isAlive()) {
                    initialization.destroyForcibly();
                    initialization.waitFor(5, TimeUnit.SECONDS);
                }
                for (var child : initialChildren) {
                    if (child.isAlive()) child.destroyForcibly();
                }
                initStopped = !initialization.isAlive()
                        && initialChildren.stream().noneMatch(ProcessHandle::isAlive);
                if (initStopped) Files.deleteIfExists(temporary.resolve("initial-password"));
            } catch (Exception ignored) {
                initStopped = false;
            }
        }
        boolean appStopped = application == null || !application.isAlive();
        boolean dbStopped = database == null || !database.isAlive();
        try {
            if (!appStopped) {
                application.destroy();
                if (!application.waitFor(15, TimeUnit.SECONDS)) {
                    application.destroyForcibly();
                    application.waitFor(10, TimeUnit.SECONDS);
                }
                appStopped = !application.isAlive();
            }
        } catch (Exception ignored) {
            // Still try to stop PostgreSQL before deciding whether removal is safe.
        }
        try {
            if (!dbStopped) {
                command(List.of(pgCtl.toString(), "-D", data.toString(), "-m", "fast", "-w", "-t", "15", "stop"), 20);
                dbStopped = database.waitFor(10, TimeUnit.SECONDS);
            }
        } catch (Exception ignored) {
            // Only terminate processes created by this session. Preserve the cluster on a forced stop.
            if (database != null && database.isAlive()) {
                var children = database.descendants().toList();
                database.destroyForcibly();
                for (var child : children) {
                    if (child.isAlive()) child.destroyForcibly();
                }
                try {
                    database.waitFor(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        try {
            if (!appStopped || !dbStopped || !initStopped || (initialization != null && !initialized)) throw new IllegalStateException();
            if (temporary != null) {
                removeTemporary();
                System.out.println("Previa encerrada e dados descartados.");
            }
        } catch (Exception error) {
            cleanupFailed = true;
            System.err.println("O encerramento nao foi confirmado. O diretorio da previa foi preservado: " + temporary);
        }
    }
    private void removeTemporary() throws Exception {
        var attributes = Files.readAttributes(temporary, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!temporary.getParent().equals(temporaryParent) || !temporary.getFileName().toString().startsWith("clara-previa-")
                || !attributes.isDirectory() || !temporary.toRealPath().equals(temporary)
                || (temporaryKey != null && !temporaryKey.equals(attributes.fileKey()))
                || ownershipMarker == null || !Files.isRegularFile(ownershipMarker, LinkOption.NOFOLLOW_LINKS)
                || !ownershipMarker.toRealPath().equals(ownershipMarker) || Files.size(ownershipMarker) != 0)
            throw new IllegalStateException("Diretorio temporario inesperado");
        Files.walkFileTree(temporary, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attrs) throws java.io.IOException {
                if (!directory.toRealPath().equals(directory) || !directory.startsWith(temporary))
                    throw new java.io.IOException("Diretorio inesperado");
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws java.io.IOException {
                if (!file.equals(ownershipMarker)) Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, java.io.IOException error) throws java.io.IOException {
                if (error != null) throw error;
                if (directory.equals(temporary)) Files.delete(ownershipMarker);
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
