package br.com.acompanhamento;

import br.com.acompanhamento.integration.pluggy.PassportCheckConsole;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class GastosApplication {
    public static void main(String[] args) {
        if (PassportCheckConsole.handles(args)) {
            System.exit(PassportCheckConsole.run(args));
            return;
        }
        SpringApplication.run(GastosApplication.class, args);
    }
}
