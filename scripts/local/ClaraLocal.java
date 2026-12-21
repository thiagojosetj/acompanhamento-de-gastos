import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.sql.DriverManager;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;


class ClaraLocal {
    private static final String ADDRESS = "http://127.0.0.1:18181/";
    private static final String USER = "clara-local";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PROTECT = """
            $ErrorActionPreference='Stop'
            Add-Type -AssemblyName System.Security
            $text=[Console]::ReadLine()
            $inputBytes=[Text.Encoding]::ASCII.GetBytes($text)
            $blob=[Security.Cryptography.ProtectedData]::Protect($inputBytes,$null,'CurrentUser')
            [Console]::Write([Convert]::ToBase64String($blob))
            """;
    private static final String UNPROTECT = """
            $ErrorActionPreference='Stop'
            Add-Type -AssemblyName System.Security
            $blob=[Convert]::FromBase64String([Console]::ReadLine())
            $data=[Security.Cryptography.ProtectedData]::Unprotect($blob,$null,'CurrentUser')
            [Console]::Write([Text.Encoding]::ASCII.GetString($data))
            """;
    private static final String CHECK_FOLDER = """
            $ErrorActionPreference='Stop'
            $path=[Environment]::CurrentDirectory
            $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
            foreach ($name in @('.', 'pgdata')) {
                $acl=[IO.Directory]::GetAccessControl([IO.Path]::Combine($path,$name))
                if ($acl.GetOwner([Security.Principal.SecurityIdentifier]) -ne $sid) { throw 'owner' }
                foreach ($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
                    if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference -ne $sid) { throw 'acl' }
                }
            }
            [Console]::Write('OK')
            """;
    private static final String PRIVATE_FOLDER = """
            $ErrorActionPreference='Stop'
            $path=[Environment]::CurrentDirectory
            $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
            $acl=New-Object Security.AccessControl.DirectorySecurity
            $acl.SetAccessRuleProtection($true,$false)
            $rule=New-Object Security.AccessControl.FileSystemAccessRule($sid,'FullControl','ContainerInherit,ObjectInherit','None','Allow')
            $acl.AddAccessRule($rule)
            [IO.Directory]::SetAccessControl($path,$acl)
            [Console]::Write('OK')
            """;

    private String stage = "validacao do pacote";
    private Path home, data, bin, powershell, javaExe;
    private String trustedPath;
    private Process database, application;
    private boolean closing;
    private boolean failed;

    public static void main(String[] args) {
        var session = new ClaraLocal();
        Runtime.getRuntime().addShutdownHook(new Thread(session::stop));
        try {
            session.run(args);
        } catch (Exception error) {
            session.failed = true;
            System.err.println("Falha na etapa de " + session.stage + ". Nenhum diario sera substituido.");
        } finally {
            session.stop();
        }
        if (session.failed) System.exit(1);
    }

    private void run(String[] args) throws Exception {
        boolean noBrowser = args.length == 2 && args[1].equals("--no-browser");
        check((args.length == 1 || noBrowser) && List.of("create", "open").contains(args[0]));
        check(System.getProperty("os.name").startsWith("Windows") && Runtime.version().feature() == 21);
        boolean create = args[0].equals("create");
        System.out.println("CLARA | DIARIO LOCAL PARA TESTES");
        System.out.println("Os dados persistem neste perfil do Windows. Use somente dados ficticios.");
        System.out.println("Para encerrar, pressione Enter quando o endereco aparecer.");
        var root = Path.of("").toRealPath();
        var jar = required(root, "app.jar");
        required(root, "postgresql.jar");
        bin = required(root, "pg/bin/postgres.exe").getParent();
        required(bin, "pg_ctl.exe");
        required(bin, "initdb.exe");
        javaExe = Path.of(System.getProperty("java.home"), "bin", "java.exe").toRealPath();
        var system = Path.of(System.getenv("SystemRoot")).toRealPath();
        powershell = system.resolve("System32/WindowsPowerShell/v1.0/powershell.exe");
        trustedPath = String.join(";", bin.toString(), javaExe.getParent().toString(),
                system.resolve("System32").toString(), system.toString());

        var profile = Path.of(System.getenv("LOCALAPPDATA"));
        check(profile.isAbsolute() && !profile.toString().startsWith("\\\\"));
        home = profile.toRealPath().resolve("ClaraDiario-v1");
        data = home.resolve("pgdata");
        stage = "reserva da porta local 18181 (feche outra instancia)";
        try (var socket = new ServerSocket(18181, 1, InetAddress.getByName("127.0.0.1"))) {
            check(socket.isBound());
        }
        if (create) {
            stage = "criacao da pasta privada (se ela ja existe, use Abrir-Diario)";
            Files.createDirectory(home);
            check("OK".equals(windows(PRIVATE_FOLDER, "")));
            Files.createFile(home.resolve("session.lock"));
        }
        stage = "abertura do diario (use Criar-Diario somente na primeira vez)";
        check(home.toRealPath().equals(home) && Files.isDirectory(home, LinkOption.NOFOLLOW_LINKS));
        try (var channel = FileChannel.open(required(home, "session.lock"), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
             var lock = channel.tryLock()) {
            check(lock != null);
            try {
                start(create, jar, noBrowser);
            } finally {
                stop();
            }
        }
    }

    private void start(boolean create, Path jar, boolean noBrowser) throws Exception {
        String dbPassword;
        String admin = null;
        if (create) {
            stage = "criacao do PostgreSQL";
            admin = token(32);
            dbPassword = token(32);
            String protectedText = windows(PROTECT, admin + ":" + dbPassword);
            check(protectedText.matches("[A-Za-z0-9+/=]{80,4096}"));
            check(windows(UNPROTECT, protectedText).equals(admin + ":" + dbPassword));
            Files.writeString(home.resolve("database.dpapi"), protectedText, StandardOpenOption.CREATE_NEW);
            initialize(admin);
        } else {
            stage = "conferencia do perfil e do banco existente";
            check(Files.readString(required(home, "ready")).equals("Clara-local-v1"));
            var secret = required(home, "database.dpapi");
            check(Files.size(secret) < 4096);
            var credentials = windows(UNPROTECT, Files.readString(secret));
            check(credentials.matches("[A-Za-z0-9_-]{43}:[A-Za-z0-9_-]{43}"));
            dbPassword = credentials.substring(44);
        }
        check(data.toRealPath().equals(data) && Files.readString(required(data, "PG_VERSION")).trim().equals("17"));
        stage = "conferencia das permissoes da pasta privada";
        check("OK".equals(windows(CHECK_FOLDER, "")));
        // Let PostgreSQL check its own lock and recover after an unclean shutdown.
        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        stage = "inicializacao do PostgreSQL";
        System.out.println("Iniciando banco local...");
        var dbReady = new CompletableFuture<Void>();
        synchronized (this) {
            check(!closing);
            database = launch(List.of(bin.resolve("postgres.exe").toString(), "-D", data.toString(),
                    "-p", Integer.toString(port), "-h", "127.0.0.1", "-c", "log_min_error_statement=panic"),
                    Map.of(), dbReady, "database system is ready to accept connections");
        }
        dbReady.get(60, TimeUnit.SECONDS);
        check(ownsDatabase());
        String jdbc = "jdbc:postgresql://127.0.0.1:" + port + "/";
        if (create) {
            stage = "criacao do usuario restrito";
            try (var conn = DriverManager.getConnection(jdbc + "postgres?socketTimeout=20", "clara_admin", admin);
                 var query = conn.createStatement()) {
                // The role secret is generated locally from a fixed URL-safe alphabet.
                check(dbPassword.matches("[A-Za-z0-9_-]{43}"));
                query.execute("CREATE ROLE clara_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD '" + dbPassword + "'");
                query.execute("CREATE DATABASE clara OWNER clara_app");
            }
            Files.writeString(home.resolve("ready"), "Clara-local-v1", StandardOpenOption.CREATE_NEW);
        }
        stage = "inicializacao da Clara";
        String password = token(18);
        var env = Map.of("DB_URL", jdbc + "clara", "DB_USERNAME", "clara_app", "DB_PASSWORD", dbPassword,
                "APP_USERNAME", USER, "APP_PASSWORD", password);
        var appReady = new CompletableFuture<Void>();
        synchronized (this) {
            check(!closing && database.isAlive());
            application = launch(List.of(javaExe.toString(), "-Xmx384m", "-XX:-UsePerfData", "-jar", jar.toString(),
                    "--server.address=127.0.0.1", "--server.port=18181",
                    "--spring.config.location=classpath:/application.properties"), env, appReady, "Tomcat started on port 18181");
        }
        appReady.get(120, TimeUnit.SECONDS);
        check(application.isAlive() && ownsDatabase());
        stage = "sessao local";
        System.out.println("Endereco: " + ADDRESS);
        System.out.println("Usuario : " + USER);
        System.out.println("Senha   : " + password);
        System.out.println("Senha valida somente nesta abertura. Pressione Enter aqui para encerrar e manter o diario.");
        if (!noBrowser && Desktop.isDesktopSupported()) {
            try {
                Desktop.getDesktop().browse(URI.create(ADDRESS));
            } catch (Exception ignored) {
                // The printed address remains available.
            }
        }
        var end = new CompletableFuture<Void>();
        Thread.startVirtualThread(() -> {
            try {
                new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
            } catch (Exception ignored) {
                // A closed console also ends the session.
            } finally {
                end.complete(null);
            }
        });
        CompletableFuture.anyOf(end, application.onExit(), database.onExit()).get();
        check(end.isDone());
    }

    private static void check(boolean ok) {
        if (!ok) throw new IllegalStateException();
    }
    private static Path required(Path root, String name) throws Exception {
        var file = root.resolve(name);
        check(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && file.toRealPath().equals(file));
        return file;
    }

    private boolean ownsDatabase() throws Exception {
        if (database == null || !database.isAlive()) return false;
        try (var lines = Files.lines(required(data, "postmaster.pid"))) {
            return lines.findFirst().orElse("").equals(Long.toString(database.pid()));
        }
    }

    private static String token(int count) {
        byte[] bytes = new byte[count];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private ProcessBuilder builder(List<String> args, Map<String, String> additions) {
        var builder = new ProcessBuilder(args).directory(home.toFile());
        var env = builder.environment();
        env.keySet().removeIf(key -> !List.of("SYSTEMROOT", "WINDIR", "PATHEXT", "COMSPEC",
                "TEMP", "TMP", "USERPROFILE", "LOCALAPPDATA", "APPDATA", "PROGRAMDATA",
                "HOMEDRIVE", "HOMEPATH", "PROGRAMFILES", "PROGRAMFILES(X86)").contains(key.toUpperCase(java.util.Locale.ROOT)));
        env.put("PATH", trustedPath);
        env.putAll(additions);
        return builder;
    }

    private String windows(String script, String value) throws Exception {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        var process = builder(List.of(powershell.toString(), "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded),
                Map.of()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            try (var input = process.getOutputStream()) {
                input.write((value + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
            check(process.waitFor(20, TimeUnit.SECONDS) && process.exitValue() == 0);
            return new String(process.getInputStream().readNBytes(4097), StandardCharsets.US_ASCII);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private synchronized void initialize(String admin) throws Exception {
        check(!closing);
        var initial = home.resolve("initial-password");
        Files.writeString(initial, admin + "\n", StandardOpenOption.CREATE_NEW);
        try {
            command(List.of(bin.resolve("initdb.exe").toString(), "-D", data.toString(), "-U", "clara_admin",
                    "-A", "scram-sha-256", "--pwfile=" + initial, "--encoding=UTF8", "--locale=C"), 120);
        } finally {
            Files.delete(initial);
        }
    }

    private void command(List<String> args, int seconds) throws Exception {
        var process = builder(args, Map.of()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        var children = new java.util.HashSet<ProcessHandle>();
        try {
            process.getOutputStream().close();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
            while (process.isAlive() && System.nanoTime() < deadline) {
                process.descendants().forEach(children::add);
                process.waitFor(100, TimeUnit.MILLISECONDS);
            }
            check(!process.isAlive() && process.exitValue() == 0 && children.stream().noneMatch(ProcessHandle::isAlive));
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(children::add);
                process.destroyForcibly();
            }
            for (var child : children) {
                if (child.isAlive()) child.destroyForcibly();
            }
            check(process.waitFor(5, TimeUnit.SECONDS));
            for (var child : children) {
                if (child.isAlive()) child.onExit().get(5, TimeUnit.SECONDS);
            }
        }
    }

    private Process launch(List<String> args, Map<String, String> env, CompletableFuture<Void> ready,
                           String message) throws Exception {
        var process = builder(args, env).redirectErrorStream(true).start();
        Thread.startVirtualThread(() -> {
            try (var lines = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                while (true) {
                    var line = lines.readLine();
                    if (line == null) break;
                    if (line.contains(message)) ready.complete(null);
                }
            } catch (Exception ignored) {
                // Never echo raw database or server output.
            } finally {
                ready.completeExceptionally(new IllegalStateException());
            }
        });
        process.getOutputStream().close();
        return process;
    }

    private synchronized void stop() {
        if (closing) return;
        closing = true;
        boolean incomplete = false;
        if (application != null && application.isAlive()) {
            application.destroy();
            try {
                check(application.waitFor(15, TimeUnit.SECONDS));
            } catch (Exception error) {
                incomplete = true;
            }
        }
        if (database != null && database.isAlive()) {
            try {
                for (int i = 0; i < 50 && database.isAlive() && !Files.exists(data.resolve("postmaster.pid")); i++) {
                    Thread.sleep(100);
                }
                check(ownsDatabase());
                command(List.of(bin.resolve("pg_ctl.exe").toString(), "-D", data.toString(),
                        "-m", "fast", "-w", "-t", "25", "stop"), 35);
                check(database.waitFor(10, TimeUnit.SECONDS));
            } catch (Exception error) {
                incomplete = true;
            }
        }
        if (incomplete) {
            failed = true;
            System.err.println("Encerramento incompleto. Preserve a pasta do diario para verificacao.");
        } else if (application != null) {
            System.out.println("Diario encerrado. Dados preservados no perfil do Windows.");
        }
    }
}
