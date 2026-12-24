import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.HttpURLConnection;
import java.net.Proxy;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.UUID;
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
    private RemoteSession remote;
    private final Map<String, String> passportEnv = new HashMap<>();
    private Mode mode;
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
            session.passportEnv.clear();
            session.stop();
        }
        if (session.failed) System.exit(1);
    }

    private void run(String[] args) throws Exception {
        boolean noBrowser = args.length == 2 && args[1].equals("--no-browser");
        diagnostics = noBrowser;
        enterStage("pacote", "validacao do pacote");
        mode = Mode.parse(args);
        check(System.getProperty("os.name").startsWith("Windows") && Runtime.version().feature() == 21);
        boolean backup = args[0].equals("backup");
        boolean restore = args[0].equals("restore");
        boolean create = args[0].equals("create") || restore;
        boolean recovered = args[0].equals("recovered") || restore;
        if (mode.mobile || mode.banks) {
            enterStage("consentimento", "confirmacao da sessao pessoal");
            check(System.console() != null);
            confirmMode(mode, System.console()::readLine, System.out);
        }
        System.out.println(mode.banks ? "CLARA | DIARIO COM LEITURA BANCARIA PESSOAL" : "CLARA | DIARIO PERSISTENTE");
        System.out.println(mode.banks ? "Os dados persistem neste perfil do Windows. Revise os movimentos antes de importar."
                : "Os dados persistem neste perfil do Windows. Para testar, use dados ficticios.");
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
        if (mode.mobile) {
            enterStage("tailscale", "conferencia do Tailscale oficial");
            remote = new RemoteSession(root);
        }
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
        if (remote != null) remote.prepare();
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
        if (mode.banks) {
            enterStage("selecao-bancos", "selecao das conexoes desta sessao");
            var store = new PassportSelection(home,
                    value -> windows(selectionScript(true), value),
                    value -> windows(selectionScript(false), value));
            var console = System.console();
            passportEnv.putAll(choosePassport(store, console::readLine, console::readPassword, System.out));
        }
        if (mode == Mode.BANKS_MOBILE) remote.confirmPrepared();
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
        var env = new HashMap<>(Map.of("DB_URL", jdbc + "clara", "DB_USERNAME", "clara_app", "DB_PASSWORD", dbPassword,
                "APP_USERNAME", USER, "APP_PASSWORD", password));
        if (mode.banks) env.putAll(passportEnv);
        if (mode == Mode.BANKS_MOBILE) env.putAll(mode.mobilePassportEnvironment(remote.approvedHost));
        var appReady = new CompletableFuture<Void>();
        var appCommand = new java.util.ArrayList<>(List.of(javaExe.toString(), "-Xmx384m", "-XX:-UsePerfData", "-jar", jar.toString(),
                "--server.address=127.0.0.1", "--server.port=18181", "--spring.config.location=classpath:/application.properties"));
        appCommand.addAll(mode.remoteArguments());
        synchronized (this) {
            check(!closing && database.isAlive());
            try {
                application = launch(appCommand, env, appReady, "Tomcat started on port 18181");
            } finally {
                env.keySet().removeIf(key -> key.startsWith("CLARA_PASSPORT_"));
                passportEnv.clear();
            }
        }
        appReady.get(120, TimeUnit.SECONDS);
        check(application.isAlive() && ownsDatabase());
        String address = remote == null ? ADDRESS : remote.startServe();
        enterStage("sessao", "sessao local");
        System.out.println("Endereco: " + address);
        System.out.println("Usuario : " + USER);
        System.out.println("Senha   : " + password);
        System.out.println("Senha valida somente nesta abertura. Pressione Enter aqui para encerrar e manter o diario.");
        if (mode.banks) System.out.println("A autorizacao bancaria local vence em 2 horas. Feche apos concluir suas revisoes.");
        if (mode == Mode.BANKS_MOBILE) {
            System.out.println("A consulta expira mesmo se o diario continuar aberto. O login expira apos 30 minutos de inatividade.");
            System.out.println("Pressione Enter para encerrar tambem o acesso privado pelo celular.");
        }
        if (remote == null && !noBrowser && Desktop.isDesktopSupported()) {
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
        if (remote == null) CompletableFuture.anyOf(end, application.onExit(), database.onExit()).get();
        else CompletableFuture.anyOf(end, application.onExit(), database.onExit(), remote.serve.onExit(), remote.monitor).get();
        check(end.isDone());
    }

    enum Mode {
        CREATE("create", false, false), OPEN("open", false, false),
        BACKUP("backup", false, false), RESTORE("restore", false, false),
        RECOVERED("recovered", false, false), MOBILE("mobile", true, false),
        BANKS("banks", false, true), BANKS_MOBILE("banks-mobile", true, true);

        final String argument;
        final boolean mobile;
        final boolean banks;

        Mode(String argument, boolean mobile, boolean banks) {
            this.argument = argument;
            this.mobile = mobile;
            this.banks = banks;
        }

        static Mode parse(String[] args) {
            boolean noBrowser = args.length == 2 && args[1].equals("--no-browser");
            check(args.length == 1 || noBrowser);
            for (Mode candidate : values()) {
                if (candidate.argument.equals(args[0])) {
                    check(!noBrowser || (!candidate.mobile && !candidate.banks));
                    return candidate;
                }
            }
            throw new IllegalStateException();
        }

        List<String> remoteArguments() {
            if (this == BANKS_MOBILE) return List.of("--spring.profiles.active=remote,passport-mobile",
                    "--server.forward-headers-strategy=none", "--server.servlet.session.cookie.secure=true");
            if (mobile) return List.of("--spring.profiles.active=remote");
            if (banks) return List.of("--server.forward-headers-strategy=none");
            return List.of();
        }

        Map<String, String> mobilePassportEnvironment(String host) {
            if (this != BANKS_MOBILE) return Map.of();
            check(host != null && validPrivateHost(host));
            return Map.of("CLARA_PASSPORT_MOBILE_ENABLED", "true", "CLARA_PASSPORT_MOBILE_HOST", host);
        }
    }

    static void confirmMode(Mode mode, java.util.function.Function<String, String> read, java.io.PrintStream output) {
        if (mode.mobile) {
            output.println("ACESSO PRIVADO PELO CELULAR | Este e o mesmo diario persistente do PC, inclusive seus dados reais.");
            output.println("Instale e conecte o Tailscale oficial nos dois aparelhos e revise as permissoes da tailnet.");
            output.println("Dispositivos autorizados pela tailnet podem acessar a pagina de login. Restrinja a rede aos aparelhos autorizados.");
            output.println("MagicDNS e HTTPS precisam estar habilitados. Nomes da maquina e da tailnet podem aparecer em registros publicos de certificados.");
            output.println("O acesso fica ativo enquanto esta janela estiver aberta. O login da Clara continua obrigatorio.");
            output.println(mode.banks ? "Esta opcao tambem exige sua autorizacao separada para consultas ao Passport."
                    : "Nesta opcao nao ha consultas ao Passport.");
            check("SIM".equals(read.apply("Autoriza o acesso privado ao diario persistente nesta sessao? Digite SIM: ")));
        }
        if (mode.banks) {
            output.println("BANCOS | Somente as suas conexoes pessoais autorizadas no Pluggy Passport.");
            output.println(mode.mobile ? "O resultado das consultas podera ser visto no diario por HTTPS pela tailnet."
                    : "Este modo abre o diario persistente neste PC, sem acesso remoto.");
            output.println("A leitura ocorre no login e a cada 60 minutos enquanto o painel estiver aberto, por ate 2 horas.");
            output.println("Os movimentos ficam para sua revisao. Nenhum lancamento e criado automaticamente.");
            output.println("O Client ID e o Client Secret podem permitir acesso amplo as conexoes selecionadas na aplicacao.");
            output.println("Autorize apenas as suas conexoes no Passport. Revogue o acesso no Passport quando quiser.");
            output.println("Fechar esta sessao encerra a leitura local, mas nao revoga a autorizacao externa.");
            check("SIM".equals(read.apply("Autoriza a leitura bancaria nesta sessao? Digite SIM: ")));
        }
    }

    private static final List<String> BANKS = List.of("BTG", "RICO", "XP");
    private static final String PASSPORT_PREFIX = "CLARA_PASSPORT_";

    static String selectionScript(boolean protect) {
        return (protect ? PROTECT : UNPROTECT).replace("$null",
                "[Text.Encoding]::ASCII.GetBytes('Clara-Passport-Selection-v1')");
    }

    static Map<String, String> choosePassport(PassportSelection store,
            java.util.function.Function<String, String> line, java.util.function.Function<String, char[]> read,
            java.io.PrintStream output) throws Exception {
        Map<String, String> remembered = Map.of();
        if (store.exists()) {
            try {
                var loaded = store.load();
                remembered = loaded;
                output.println("Selecao lembrada: " + String.join(", ", BANKS.stream()
                        .filter(bank -> loaded.containsKey(PASSPORT_PREFIX + bank)).toList()));
            } catch (Exception ignored) {
                output.println("Selecao lembrada indisponivel. Informe os itens manualmente.");
            }
            String choice = line.apply("USAR selecao (se disponivel), EDITAR ou ESQUECER [manual]: ");
            if ("USAR".equals(choice) && !remembered.isEmpty()) return readPassport(read, remembered);
            if ("ESQUECER".equals(choice)) {
                try {
                    store.forget();
                    output.println("Selecao esquecida.");
                } catch (Exception ignored) {
                    output.println("Nao foi possivel esquecer a selecao.");
                }
            }
        }
        var environment = readPassport(read);
        if ("SIM".equals(line.apply("Lembrar somente os bancos e item IDs no Windows? Digite SIM para salvar [nao]: "))) {
            try {
                store.save(environment);
                output.println("Selecao lembrada no Windows.");
            } catch (Exception ignored) {
                output.println("Nao foi possivel salvar a selecao. A leitura desta sessao permanece disponivel.");
            }
        }
        return environment;
    }

    static Map<String, String> readPassport(java.util.function.Function<String, char[]> read) {
        return readPassport(read, null);
    }

    private static Map<String, String> readPassport(java.util.function.Function<String, char[]> read, Map<String, String> remembered) {
        char[][] fields = new char[5][];
        try {
            fields[0] = read.apply("Client ID do Passport: ");
            fields[1] = read.apply("Client Secret do Passport: ");
            if (remembered != null) {
                var environment = new HashMap<>(remembered);
                addPassportCredentials(environment, fields[0], fields[1]);
                return environment;
            }
            fields[2] = read.apply("itemId BTG PF (Enter para omitir): ");
            fields[3] = read.apply("itemId Rico (Enter para omitir): ");
            fields[4] = read.apply("itemId XP Banking (Enter para omitir): ");
            return passportEnvironment(fields[0], fields[1], fields[2], fields[3], fields[4]);
        } finally {
            for (char[] field : fields) if (field != null) Arrays.fill(field, '\0');
        }
    }

    static Map<String, String> passportEnvironment(char[] id, char[] secret, char[] btg, char[] rico, char[] xp) {
        var environment = passportItems(btg, rico, xp);
        addPassportCredentials(environment, id, secret);
        return environment;
    }

    private static void addPassportCredentials(Map<String, String> environment, char[] id, char[] secret) {
        environment.put("CLARA_PASSPORT_ENABLED", "true");
        environment.put("CLARA_PASSPORT_CLIENT_ID", passportCredential(id));
        environment.put("CLARA_PASSPORT_CLIENT_SECRET", passportCredential(secret));
    }

    private static Map<String, String> passportItems(char[]... selected) {
        var environment = new HashMap<String, String>();
        var items = new HashSet<UUID>();
        for (int index = 0; index < BANKS.size(); index++) {
            check(selected[index] != null);
            if (selected[index].length == 0) continue;
            String raw = new String(selected[index]);
            check(raw.matches("[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}"));
            UUID item = UUID.fromString(raw);
            check(items.add(item));
            environment.put(PASSPORT_PREFIX + BANKS.get(index), item.toString());
        }
        check(!items.isEmpty());
        return environment;
    }

    @FunctionalInterface
    interface SelectionCodec {
        String apply(String value) throws Exception;
    }

    static final class PassportSelection {
        private final Path directory, file;
        private final SelectionCodec protect, unprotect;

        PassportSelection(Path directory, SelectionCodec protect, SelectionCodec unprotect) {
            this.directory = directory;
            this.file = directory.resolve("passport-selection.dpapi");
            this.protect = protect;
            this.unprotect = unprotect;
        }

        boolean exists() {
            return !Files.notExists(file, LinkOption.NOFOLLOW_LINKS);
        }

        Map<String, String> load() throws Exception {
            var blob = required(directory, file.getFileName().toString());
            check(Files.size(blob) <= 4096);
            String encrypted = Files.readString(blob, StandardCharsets.US_ASCII);
            check(encrypted.matches("[A-Za-z0-9+/=]{80,4096}"));
            String[] fields = unprotect.apply(encrypted).split(":", -1);
            check(fields.length == 4 && fields[0].equals("selection-v1"));
            return passportItems(fields[1].toCharArray(), fields[2].toCharArray(), fields[3].toCharArray());
        }

        void save(Map<String, String> environment) throws Exception {
            if (exists()) required(directory, file.getFileName().toString());
            String payload = "selection-v1:" + String.join(":", BANKS.stream()
                    .map(bank -> environment.getOrDefault(PASSPORT_PREFIX + bank, "")).toList());
            String encrypted = protect.apply(payload);
            check(encrypted.matches("[A-Za-z0-9+/=]{80,4096}") && unprotect.apply(encrypted).equals(payload));
            Path temp = Files.createTempFile(directory, "passport-selection-", ".tmp");
            try {
                Files.writeString(temp, encrypted, StandardCharsets.US_ASCII);
                Files.move(temp, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        }

        void forget() throws Exception {
            Files.delete(required(directory, file.getFileName().toString()));
        }
    }

    private static String passportCredential(char[] field) {
        check(field != null && field.length > 0 && field.length <= 512);
        String value = new String(field);
        check(value.matches("[a-zA-Z0-9._~+/=-]{1,512}"));
        return value;
    }

    private final class RemoteSession {
        private final Path cli;
        private final String script;
        private String approvedHost;
        private Process serve;
        private final CompletableFuture<Void> monitor = new CompletableFuture<>();

        RemoteSession(Path root) throws Exception {
            cli = required(Path.of(System.getenv("ProgramFiles")).toRealPath(), "Tailscale/tailscale.exe");
            script = Files.readString(required(root, "ClaraTailnet.ps1"), StandardCharsets.UTF_8);
        }

        void prepare() throws Exception {
            enterStage("tailscale", "pre-verificacao do acesso privado");
            check("OK".equals(rules("""
                    $signature = Get-AuthenticodeSignature -LiteralPath (Value 0)
                    Require-Private ($signature.Status -eq 'Valid' -and $signature.SignerCertificate.Subject -match '(^|,\\s*)CN=Tailscale Inc\\.?(,|$)')
                    [Console]::Write('OK')
                    """, cli.toString())));
            approvedHost = emptyTailnet();
            check(validPrivateHost(approvedHost));
        }

        void confirmPrepared() throws Exception {
            check(validPrivateHost(approvedHost) && approvedHost.equals(emptyTailnet()));
        }

        private String emptyTailnet() throws Exception {
            return rules("""
                    Require-Private (Test-EmptyConfig (Value 1))
                    Require-Private (Test-EmptyConfig (Value 2))
                    Assert-NoServices (Value 3)
                    [Console]::Write((Get-PrivateHost (Value 0)))
                    """, tail("status", "--json"), tail("serve", "status", "--json"),
                    tail("funnel", "status", "--json"), tail("serve", "get-config", "--all"));
        }

        private String tail(String... args) throws Exception {
            var command = new java.util.ArrayList<>(List.of(cli.toString()));
            command.addAll(List.of(args));
            return capture(command, "", 2 * 1024 * 1024);
        }

        private String rules(String expression, String... values) throws Exception {
            String input = String.join("|", Arrays.stream(values).map(value ->
                    Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8))).toList());
            String source = script + "\n$values=[Console]::ReadLine().Split('|')\n"
                    + "function Value([int] $index) { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($values[$index])) }\n"
                    + expression;
            String encoded = Base64.getEncoder().encodeToString(source.getBytes(StandardCharsets.UTF_16LE));
            return capture(List.of(powershell.toString(), "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded), input, 4096).strip();
        }

        String startServe() throws Exception {
            enterStage("serve", "conferencia do aplicativo e inicio do Serve privado");
            verifyListener();
            verifyRemoteHttp(ADDRESS);
            confirmPrepared();
            synchronized (ClaraLocal.this) {
                check(!closing && application.isAlive() && ownsDatabase());
                serve = builder(List.of(cli.toString(), "serve", "--https=443", "http://127.0.0.1:18181"), Map.of())
                        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                serve.getOutputStream().close();
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            String address = "https://" + approvedHost + "/";
            while (System.nanoTime() < deadline) {
                check(serve.isAlive() && application.isAlive() && ownsDatabase());
                String config = tail("serve", "status", "--json");
                if (emptyConfig(config)) { Thread.sleep(250); continue; }
                verifyServe(config);
                try {
                    verifyRemoteHttp(address);
                    if (mode == Mode.BANKS_MOBILE) verifyListener();
                    check(serve.isAlive() && application.isAlive());
                    Thread.startVirtualThread(this::monitorServe);
                    return address;
                } catch (java.io.IOException error) {
                    // Certificate provisioning can take time. Never bypass the TLS check.
                    Thread.sleep(500);
                }
            }
            throw new IllegalStateException();
        }

        private void verifyListener() throws Exception {
            check("OK".equals(rules("""
                    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort 18181)
                    Require-Private ($listeners.Count -eq 1 -and $listeners[0].LocalAddress -ceq '127.0.0.1' -and
                        $listeners[0].OwningProcess -eq [long](Value 0))
                    [Console]::Write('OK')
                    """, Long.toString(application.pid()))));
        }

        private void verifyServe(String config) throws Exception {
            check("OK".equals(rules("""
                    $name = Get-PrivateHost (Value 0)
                    Require-Private ($name -ceq (Value 1))
                    Assert-PrivateServe (Value 2) $name
                    if (-not (Test-EmptyConfig (Value 3))) { Assert-PrivateServe (Value 3) $name }
                    Assert-NoServices (Value 4)
                    [Console]::Write('OK')
                    """, tail("status", "--json"), approvedHost, config, tail("funnel", "status", "--json"),
                    tail("serve", "get-config", "--all"))));
        }

        private void monitorServe() {
            try {
                while (serve.isAlive() && application.isAlive()) {
                    Thread.sleep(5000);
                    if (!serve.isAlive() || !application.isAlive()) break;
                    verifyServe(tail("serve", "status", "--json"));
                    if (mode == Mode.BANKS_MOBILE) {
                        check(ownsDatabase());
                        verifyListener();
                    }
                }
                monitor.complete(null);
            } catch (Exception error) {
                monitor.completeExceptionally(error);
            }
        }

        void stopServe() throws Exception {
            if (serve == null) return;
            terminateCommand(serve, new java.util.HashSet<>());
        }

        void verifyStopped() throws Exception {
            if (serve == null) return;
            // A foreground session should disappear when its own client disconnects. Do not reset anyone else's settings.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline) {
                if (emptyConfig(tail("serve", "status", "--json")) && emptyConfig(tail("funnel", "status", "--json"))) return;
                Thread.sleep(250);
            }
            throw new IllegalStateException();
        }
    }

    static boolean validPrivateHost(String host) {
        String label = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
        return host.matches(label + "\\." + label + "\\.ts\\.net");
    }

    private static boolean emptyConfig(String json) { return json.matches("\\s*(null|\\{\\s*})\\s*"); }

    static boolean secureSessionCookie(List<String> cookies) {
        var sessions = cookies.stream().filter(cookie -> cookie.startsWith("JSESSIONID=")).toList();
        if (sessions.size() != 1 || !sessions.get(0).matches("JSESSIONID=[^;,\\s]+(?:;[^,]*)?")) return false;
        var attributes = Arrays.stream(sessions.get(0).split(";", -1)).skip(1).map(String::strip)
                .map(value -> value.toLowerCase(java.util.Locale.ROOT)).toList();
        return attributes.contains("secure") && attributes.contains("httponly") && attributes.contains("samesite=strict")
                && attributes.stream().filter(attribute -> attribute.startsWith("samesite=")).count() == 1;
    }

    private static void verifyRemoteHttp(String base) throws Exception {
        HttpURLConnection csrf = (HttpURLConnection) URI.create(base + "api/csrf").toURL().openConnection(Proxy.NO_PROXY);
        HttpURLConnection anonymous = (HttpURLConnection) URI.create(base + "api/transactions?month=2026-01").toURL().openConnection(Proxy.NO_PROXY);
        try {
            for (HttpURLConnection connection : List.of(csrf, anonymous)) {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
            }
            int csrfStatus = csrf.getResponseCode();
            if (transientGatewayStatus(csrfStatus)) throw new java.io.IOException("HTTPS ainda indisponivel.");
            var cookies = csrf.getHeaderFields().entrySet().stream().filter(entry -> "Set-Cookie".equalsIgnoreCase(entry.getKey()))
                    .flatMap(entry -> entry.getValue().stream()).toList();
            int anonymousStatus = anonymous.getResponseCode();
            if (transientGatewayStatus(anonymousStatus)) throw new java.io.IOException("HTTPS ainda indisponivel.");
            check(remoteHttpReady(csrfStatus, anonymousStatus, cookies));
        } finally {
            csrf.disconnect();
            anonymous.disconnect();
        }
    }

    static boolean remoteHttpReady(int csrfStatus, int anonymousStatus, List<String> cookies) {
        return csrfStatus == 200 && anonymousStatus == 401 && secureSessionCookie(cookies);
    }

    static boolean transientGatewayStatus(int status) {
        return status == 502 || status == 503 || status == 504;
    }

    private String capture(List<String> args, String input, int maximum) throws Exception {
        var child = builder(args, Map.of()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        var output = new CompletableFuture<byte[]>();
        var sent = new CompletableFuture<Void>();
        Thread.startVirtualThread(() -> {
            try (var stream = child.getInputStream()) { output.complete(stream.readNBytes(maximum + 1)); }
            catch (Exception error) { output.completeExceptionally(error); }
        });
        Thread.startVirtualThread(() -> {
            try (var stream = child.getOutputStream()) {
                if (!input.isEmpty()) stream.write((input + "\r\n").getBytes(StandardCharsets.UTF_8));
                sent.complete(null);
            } catch (Exception error) { sent.completeExceptionally(error); }
        });
        var descendants = new java.util.HashSet<ProcessHandle>();
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while (child.isAlive() && System.nanoTime() < deadline) {
                observeDescendants(child, descendants);
                child.waitFor(50, TimeUnit.MILLISECONDS);
            }
            check(!child.isAlive() && child.exitValue() == 0);
            sent.get(1, TimeUnit.SECONDS);
            byte[] bytes = output.get(1, TimeUnit.SECONDS);
            check(bytes.length <= maximum);
            return new String(bytes, StandardCharsets.UTF_8);
        } finally {
            terminateCommand(child, descendants);
        }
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
        restrictInheritedEnvironment(env);
        env.put("PATH", trustedPath);
        env.putAll(additions);
        return builder;
    }

    static void restrictInheritedEnvironment(Map<String, String> env) {
        env.keySet().removeIf(key -> !List.of("SYSTEMROOT", "WINDIR", "PATHEXT", "COMSPEC",
                "TEMP", "TMP", "USERPROFILE", "LOCALAPPDATA", "APPDATA", "PROGRAMDATA",
                "HOMEDRIVE", "HOMEPATH", "PROGRAMFILES", "PROGRAMFILES(X86)").contains(key.toUpperCase(java.util.Locale.ROOT)));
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
        if (remote != null) {
            try { remote.stopServe(); }
            catch (Exception error) { incomplete = true; }
        }
        if (application != null && application.isAlive()) {
            application.destroy();
            try {
                if (remote != null && !application.waitFor(5, TimeUnit.SECONDS)) application.destroyForcibly();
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
        if (remote != null) {
            try { remote.verifyStopped(); }
            catch (Exception error) { incomplete = true; }
        }
        if (incomplete) {
            failed = true;
            System.err.println("Encerramento incompleto. Preserve a pasta do diario para verificacao.");
        } else if (application != null) {
            System.out.println("Diario encerrado. Dados preservados no perfil do Windows.");
        }
    }
}
