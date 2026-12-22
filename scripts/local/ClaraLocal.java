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
import java.util.Arrays;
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
    private boolean diagnostics;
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
        diagnostics = noBrowser;
        enterStage("pacote", "validacao do pacote");
        check((args.length == 1 || noBrowser)
                && List.of("create", "open", "backup", "restore", "recovered").contains(args[0]));
        check(System.getProperty("os.name").startsWith("Windows") && Runtime.version().feature() == 21);
        boolean backup = args[0].equals("backup");
        boolean restore = args[0].equals("restore");
        boolean create = args[0].equals("create") || restore;
        boolean recovered = args[0].equals("recovered") || restore;
        System.out.println("CLARA | DIARIO LOCAL PARA TESTES");
        System.out.println("Os dados persistem neste perfil do Windows. Use somente dados ficticios.");
        if (recovered) System.out.println("COPIA RECUPERADA | O diario principal permanece separado.");
        if (!backup && !restore) System.out.println("Para encerrar, pressione Enter quando o endereco aparecer.");
        var root = Path.of("").toRealPath();
        var jar = required(root, "app.jar");
        required(root, "postgresql.jar");
        required(root, "finance-tools.jar");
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
        home = profile.toRealPath().resolve(recovered ? "ClaraRecuperado-v1" : "ClaraDiario-v1");
        data = home.resolve("pgdata");
        enterStage("porta", "reserva da porta local 18181 (feche outra instancia)");
        try (var socket = new ServerSocket(18181, 1, InetAddress.getByName("127.0.0.1"))) {
            check(socket.isBound());
        }
        if (backup) required(bin, "pg_dump.exe");
        if (restore) required(bin, "pg_restore.exe");
        var copy = new LocalCopy(noBrowser);
        try {
            if (restore) {
                enterStage("destino", "conferencia do destino (a copia recuperada precisa de uma pasta nova)");
                check(Files.notExists(home, LinkOption.NOFOLLOW_LINKS));
                enterStage("leitura-copia", "leitura da copia e confirmacao da senha");
                copy.read();
            }
            if (backup) {
                enterStage("senha-copia", "confirmacao da senha da copia");
                copy.askPassword(true);
            }
            session(create, jar, noBrowser, backup, restore, copy);
        } finally {
            copy.clear();
        }
    }

    private void session(boolean create, Path jar, boolean noBrowser, boolean backup, boolean restore, LocalCopy copy) throws Exception {
        if (create) {
            enterStage("pasta", "criacao da pasta privada (se ela ja existe, use Abrir-Diario)");
            Files.createDirectory(home);
            check("OK".equals(windows(PRIVATE_FOLDER, "")));
            Files.createFile(home.resolve("session.lock"));
        }
        enterStage("trava", "abertura do diario (use Criar-Diario somente na primeira vez)");
        check(home.toRealPath().equals(home) && Files.isDirectory(home, LinkOption.NOFOLLOW_LINKS));
        try (var channel = FileChannel.open(required(home, "session.lock"), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
             var lock = channel.tryLock()) {
            check(lock != null);
            try {
                start(create, jar, noBrowser, backup, restore, copy);
            } finally {
                stop();
            }
        }
    }

    private void start(boolean create, Path jar, boolean noBrowser, boolean backup, boolean restore, LocalCopy copy) throws Exception {
        String dbPassword;
        String admin = null;
        if (create) {
            enterStage("credenciais", "criacao das credenciais do PostgreSQL");
            admin = token(32);
            dbPassword = token(32);
            String protectedText = windows(PROTECT, admin + ":" + dbPassword);
            check(protectedText.matches("[A-Za-z0-9+/=]{80,4096}"));
            check(windows(UNPROTECT, protectedText).equals(admin + ":" + dbPassword));
            Files.writeString(home.resolve("database.dpapi"), protectedText, StandardOpenOption.CREATE_NEW);
            initialize(admin);
        } else {
            enterStage("perfil", "conferencia do perfil e do banco existente");
            check(Files.readString(required(home, "ready")).equals("Clara-local-v1"));
            var secret = required(home, "database.dpapi");
            check(Files.size(secret) < 4096);
            var credentials = windows(UNPROTECT, Files.readString(secret));
            check(credentials.matches("[A-Za-z0-9_-]{43}:[A-Za-z0-9_-]{43}"));
            dbPassword = credentials.substring(44);
        }
        enterStage("cluster", "conferencia dos arquivos do PostgreSQL");
        check(data.toRealPath().equals(data) && Files.readString(required(data, "PG_VERSION")).trim().equals("17")
                && Files.size(required(data, "global/pg_control")) > 0);
        enterStage("permissoes", "conferencia das permissoes da pasta privada");
        check("OK".equals(windows(CHECK_FOLDER, "")));
        // Let PostgreSQL check its own lock and recover after an unclean shutdown.
        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        enterStage("postgres", "inicializacao do PostgreSQL");
        System.out.println("Iniciando banco local...");
        var dbReady = new CompletableFuture<Void>();
        synchronized (this) {
            check(!closing);
            database = launch(List.of(bin.resolve("postgres.exe").toString(), "-D", data.toString(),
                    "-p", Integer.toString(port), "-h", "127.0.0.1", "-c", "log_min_error_statement=panic"),
                    Map.of(), dbReady, "database system is ready to accept connections");
        }
        dbReady.get(60, TimeUnit.SECONDS);
        enterStage("identidade-postgres", "conferencia do processo PostgreSQL");
        check(ownsDatabase());
        String jdbc = "jdbc:postgresql://127.0.0.1:" + port + "/";
        if (create) {
            enterStage("usuario-banco", "criacao do usuario restrito");
            try (var conn = DriverManager.getConnection(jdbc + "postgres?socketTimeout=20", "clara_admin", admin);
                 var query = conn.createStatement()) {
                // The role secret is generated locally from a fixed URL-safe alphabet.
                check(dbPassword.matches("[A-Za-z0-9_-]{43}"));
                query.execute("CREATE ROLE clara_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD '" + dbPassword + "'");
                query.execute("CREATE DATABASE clara OWNER clara_app");
            }
            if (restore) {
                enterStage("restauracao", "restauracao da copia no banco novo");
                copy.transfer(true, port, dbPassword);
                enterStage("identidade-copia", "conferencia da identidade do diario recuperado");
                verifyLocalOwners(jdbc, dbPassword);
            }
            enterStage("marcador-ready", "registro da inicializacao do diario");
            Files.writeString(home.resolve("ready"), "Clara-local-v1", StandardOpenOption.CREATE_NEW);
            if (restore) {
                System.out.println("Copia restaurada separadamente. Confira em Abrir-Recuperado.cmd.");
                return;
            }
        }
        if (backup) {
            enterStage("backup", "criacao da copia protegida");
            copy.transfer(false, port, dbPassword);
            return;
        }
        enterStage("aplicacao", "inicializacao da Clara");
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
        enterStage("sessao", "sessao local");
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

    private static void verifyLocalOwners(String jdbc, String secret) throws Exception {
        try (var conn = DriverManager.getConnection(jdbc + "clara?socketTimeout=20", "clara_app", secret);
             var tables = conn.prepareStatement("""
                     SELECT c.table_name FROM information_schema.columns c
                     JOIN information_schema.tables t ON t.table_schema = c.table_schema AND t.table_name = c.table_name
                     WHERE c.table_schema = 'public' AND t.table_type = 'BASE TABLE' AND c.column_name = 'owner_id'
                     """);
             var names = tables.executeQuery()) {
            boolean transactionTable = false;
            while (names.next()) {
                String table = names.getString(1);
                check(table.matches("[a-z][a-z0-9_]{0,62}"));
                if (table.equals("manual_transactions")) transactionTable = true;
                try (var owners = conn.prepareStatement("SELECT 1 FROM public.\"" + table + "\" WHERE owner_id::text <> ? LIMIT 1")) {
                    owners.setString(1, USER);
                    try (var differentOwner = owners.executeQuery()) {
                        check(!differentOwner.next());
                    }
                }
            }
            check(transactionTable);
        }
    }

    private final class LocalCopy {
        private final boolean unattended;
        private final BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        private char[] password;
        private byte[] dump;

        LocalCopy(boolean noBrowser) {
            unattended = noBrowser && System.console() == null;
        }

        private char[] prompt(String label) throws Exception {
            if (unattended) {
                var value = input.readLine();
                check(value != null);
                return value.toCharArray();
            }
            check(System.console() != null);
            return System.console().readPassword("%s", label);
        }

        void askPassword(boolean confirm) throws Exception {
            System.out.println("Guarde a senha da copia em local seguro. Use uma frase longa e exclusiva.");
            password = prompt("Senha da copia (minimo de 12 caracteres): ");
            check(password != null && password.length >= 12);
            boolean nonblank = false;
            for (char c : password) if (!Character.isWhitespace(c)) nonblank = true;
            check(nonblank);
            if (confirm) {
                char[] again = prompt("Confirme a senha: ");
                try {
                    check(Arrays.equals(password, again));
                } finally {
                    if (again != null) Arrays.fill(again, '\0');
                }
            }
        }

        void read() throws Exception {
            System.out.println("Abra somente um arquivo .gastosbackup criado por voce com este diario.");
            Path file;
            if (unattended) {
                file = Path.of(input.readLine());
            } else {
                var dialog = new javax.swing.JFileChooser(home.getParent().resolve("ClaraDiario-v1/copias").toFile());
                dialog.setDialogTitle("Escolha sua copia da Clara");
                dialog.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Copia da Clara", "gastosbackup"));
                check(dialog.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION);
                file = dialog.getSelectedFile().toPath();
            }
            check(file.isAbsolute() && !file.toString().startsWith("\\\\")
                    && file.getFileName().toString().endsWith(".gastosbackup")
                    && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && file.equals(file.toRealPath()));
            askPassword(false);
            dump = FinanceBackup.readEncrypted(file, password);
            check(dump.length > 5 && new String(dump, 0, 5, StandardCharsets.US_ASCII).equals("PGDMP"));
        }

        void transfer(boolean restore, int port, String secret) throws Exception {
            var args = new java.util.ArrayList<>(List.of(bin.resolve(restore ? "pg_restore.exe" : "pg_dump.exe").toString(),
                    "--no-password", "--no-owner", "--no-acl", "-h", "127.0.0.1", "-p", Integer.toString(port),
                    "-U", "clara_app", "-d", "clara"));
            args.addAll(restore ? List.of("--exit-on-error", "--single-transaction") : List.of("--format=custom"));
            var child = builder(args, Map.of("PGPASSWORD", secret)).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            CompletableFuture.delayedExecutor(120, TimeUnit.SECONDS).execute(() -> {
                if (child.isAlive()) child.destroyForcibly();
            });
            try {
                try (var stream = child.getOutputStream()) {
                    if (restore) stream.write(dump);
                }
                if (!restore) {
                    int max = 64 * 1024 * 1024;
                    dump = child.getInputStream().readNBytes(max + 1);
                    check(dump.length > 0 && dump.length <= max);
                }
                check(child.waitFor(120, TimeUnit.SECONDS) && child.exitValue() == 0);
            } finally {
                if (child.isAlive()) child.destroyForcibly();
                check(child.waitFor(5, TimeUnit.SECONDS));
            }
            if (!restore) {
                var folder = home.resolve("copias");
                if (Files.notExists(folder, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(folder);
                check(folder.toRealPath().equals(folder) && Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS));
                var stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss"));
                var output = folder.resolve("Clara-" + stamp + "-" + token(6) + ".gastosbackup");
                FinanceBackup.writeEncrypted(output, password, dump);
                System.out.println("Copia salva em %LOCALAPPDATA%\\ClaraDiario-v1\\copias\\" + output.getFileName());
                if (!unattended && Desktop.isDesktopSupported()) {
                    try {
                        Desktop.getDesktop().open(folder.toFile());
                    } catch (Exception ignored) {
                        // The relative path is printed even without a file manager.
                    }
                }
            }
        }

        void clear() {
            if (password != null) Arrays.fill(password, '\0');
            if (dump != null) Arrays.fill(dump, (byte) 0);
        }
    }

    private static void check(boolean ok) {
        if (!ok) throw new IllegalStateException();
    }

    private void enterStage(String code, String description) {
        stage = description;
        if (diagnostics) System.out.println("CLARA_ETAPA: " + code);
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
        enterStage("initdb", "inicializacao dos arquivos pelo initdb");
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
                observeDescendants(process, children);
                process.waitFor(50, TimeUnit.MILLISECONDS);
            }
            check(!process.isAlive() && process.exitValue() == 0);
            // A successful initdb/pg_ctl can exit just before its observed children finish.
            long grace = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (true) {
                observeDescendants(process, children);
                if (children.stream().noneMatch(ProcessHandle::isAlive)) break;
                check(System.nanoTime() < grace);
                Thread.sleep(50);
            }
        } finally {
            terminateCommand(process, children);
        }
    }

    private static void observeDescendants(Process process, java.util.Set<ProcessHandle> children) {
        if (process.isAlive()) process.descendants().forEach(children::add);
        for (var child : List.copyOf(children)) {
            if (child.isAlive()) child.descendants().forEach(children::add);
        }
    }

    private static void terminateCommand(Process process, java.util.Set<ProcessHandle> children) throws Exception {
        // Use only handles obtained from this command's process tree, never a name or an unrelated PID.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (true) {
            observeDescendants(process, children);
            if (!process.isAlive() && children.stream().noneMatch(ProcessHandle::isAlive)) return;
            if (process.isAlive()) process.destroyForcibly();
            for (var child : children) {
                if (child.isAlive()) child.destroyForcibly();
            }
            check(System.nanoTime() < deadline);
            Thread.sleep(50);
        }
    }

    private Process launch(List<String> args, Map<String, String> env, CompletableFuture<Void> ready,
                           String message) throws Exception {
        var process = builder(args, env).redirectErrorStream(true).start();
        process.onExit().thenRun(() -> ready.completeExceptionally(new IllegalStateException()));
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
