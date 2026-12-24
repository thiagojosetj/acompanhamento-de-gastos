package br.com.acompanhamento.integration.pluggy;

import java.io.Console;
import java.io.PrintWriter;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Interactive diagnostics only. Runs before Spring, with no diary or web endpoint. */
public final class PassportCheckConsole {
    private static final String OPTION = "--verificar-passport";

    private PassportCheckConsole() { }

    public static boolean handles(String[] args) {
        return Arrays.stream(args).anyMatch(arg -> arg.startsWith(OPTION));
    }

    public static int run(String[] args) {
        Console console = System.console();
        if (args.length != 1 || !OPTION.equals(args[0]) || console == null) return 2;
        if (!safeRuntime(System::getProperty)) {
            console.printf("Feche a depuração de rede do Java antes de verificar o Passport.%n");
            return 2;
        }
        // This dedicated process exits without starting Spring. Override net.properties before HttpClient loads.
        System.setProperty("jdk.httpclient.HttpClient.log", "");
        return execute(prompt -> console.readPassword("%s", prompt), console.writer(),
                (bank, item, id, secret) -> PassportClient.create().checkAccess(bank, item, id, secret));
    }

    static boolean safeRuntime(Function<String, String> property) {
        for (String key : new String[]{"jdk.httpclient.HttpClient.log", "jdk.internal.httpclient.debug",
                "jdk.internal.httpclient.hpack.debug", "jdk.internal.httpclient.hpack.log.level",
                "javax.net.debug", "jdk.internal.httpclient.disableHostnameVerification"}) {
            if (property.apply(key) != null) return false;
        }
        return true;
    }

    static int execute(Function<String, char[]> read, PrintWriter output, Checker checker) {
        output.println("Clara | Verificar permissões do Pluggy Passport");
        output.println("Use apenas suas conexões pessoais já autorizadas no Passport.");
        output.println("A Clara enviará suas credenciais da API ao Pluggy para verificar conexão e consentimento.");
        output.println("Não solicita contas, saldos ou extratos. Não abre o diário nem salva suas chaves.");
        output.println("As respostas ficam ocultas. Nunca digite a senha do banco ou do diário.");
        try {
            if (!"SIM".equals(input(read, "Digite SIM para verificar ou Enter para cancelar > "))) {
                output.println("Verificação cancelada.");
                return 2;
            }
            output.println("Informe o itemId de cada conexão. Deixe em branco para pular uma instituição.");
            Map<Bank, UUID> items = new EnumMap<>(Bank.class);
            for (Bank bank : Bank.values()) {
                String value = input(read, bank.label + " > ");
                if (value.isEmpty()) continue;
                if (!value.matches("[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}")
                        || items.containsValue(UUID.fromString(value))) {
                    output.println("Use um itemId válido e diferente para cada instituição.");
                    return 2;
                }
                items.put(bank, UUID.fromString(value));
            }
            if (items.isEmpty()) {
                output.println("Nenhuma conexão selecionada. Autorize uma instituição pelo Passport primeiro.");
                return 2;
            }
            String id = credential(read, "Client ID do Passport > ");
            String secret = credential(read, "Client Secret do Passport > ");
            output.println("O resultado indica permissões. Não confirma a existência de conta, cartão ou lançamentos.");
            boolean complete = true;
            for (var entry : items.entrySet()) {
                if (Thread.currentThread().isInterrupted()) {
                    output.println("Verificação interrompida.");
                    return 1;
                }
                Bank bank = entry.getKey();
                PassportClient.Access result;
                try {
                    result = checker.check(bank.key, entry.getValue(), id, secret);
                } catch (RuntimeException failure) {
                    result = PassportClient.Access.UNAVAILABLE;
                }
                output.println(bank.label + " • " + message(result));
                complete &= result == PassportClient.Access.ACCOUNT || result == PassportClient.Access.CARD
                        || result == PassportClient.Access.BOTH;
            }
            return complete ? 0 : 1;
        } catch (RuntimeException | java.io.IOError failure) {
            output.println("Entrada interrompida ou inválida. Confira os campos no Passport e tente novamente.");
            return 2;
        } finally {
            output.flush();
        }
    }

    private static String input(Function<String, char[]> read, String prompt) {
        char[] value = read.apply(prompt);
        if (value == null) throw new IllegalArgumentException();
        try {
            return new String(value);
        } finally {
            Arrays.fill(value, '\0');
        }
    }

    private static String credential(Function<String, char[]> read, String prompt) {
        String value = input(read, prompt);
        if (!value.matches("[a-zA-Z0-9._~+/=-]{1,512}")) throw new IllegalArgumentException();
        return value;
    }

    private static String message(PassportClient.Access result) {
        return switch (result) {
            case ACCOUNT -> "Permissão para conta.";
            case CARD -> "Permissão para cartão.";
            case BOTH -> "Permissão para conta e cartão.";
            case CONSENT -> "Confira ou renove o consentimento no Passport.";
            case CONNECTION -> "Confira a instituição e a conexão escolhida no Passport.";
            case TRY_LATER -> "Tente novamente mais tarde.";
            case UNAVAILABLE -> "Verificação indisponível. Confira a rede e as credenciais do Passport.";
        };
    }

    @FunctionalInterface
    interface Checker {
        PassportClient.Access check(String bank, UUID item, String id, String secret);
    }

    private enum Bank {
        BTG("btg", "BTG PF"), RICO("rico", "Rico Investimentos"), XP("xp", "XP Banking");

        private final String key;
        private final String label;

        Bank(String key, String label) {
            this.key = key;
            this.label = label;
        }
    }
}
