package apoio;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

/** Liga a Arena do aluno: o servidor simples dos caps. 1 a 3 ou o Spring Boot do cap. 4 em diante. */
public final class Servidores {

    /** Quanto a espera longa espera nos testes (a Arena de verdade espera 25 s). */
    public static final Duration ESPERA = Duration.ofSeconds(1);

    private Servidores() {
    }

    /** O servidor do JDK dos caps. 1 a 3 (aluno.ServidorSimples), numa porta livre. */
    public static Servidor simples() {
        aluno.ServidorSimples s = aluno.ServidorSimples.iniciar(0, ESPERA);
        return new Servidor() {
            public String url() {
                return "http://localhost:" + s.porta();
            }

            public void close() {
                s.parar();
            }
        };
    }

    /** A Arena em Spring Boot (aluno.ArenaApplication), numa porta livre e com um banco em memória só dela. */
    public static Ligado spring(String... propriedades) {
        return spring(new Class<?>[0], propriedades);
    }

    /** O mesmo, com classes de configuração do teste (um juiz falso, um relógio de teste). */
    public static Ligado spring(Class<?>[] extras, String... propriedades) {
        Map<String, String> args = new LinkedHashMap<>();
        args.put("server.port", "0");
        args.put("spring.datasource.url", "jdbc:h2:mem:t" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE");
        args.put("arena.espera", ESPERA.toString());
        args.put("spring.main.banner-mode", "off");
        args.put("logging.level.root", "WARN");
        for (String p : propriedades) {
            int igual = p.indexOf('=');
            args.put(p.substring(0, igual), p.substring(igual + 1));
        }
        List<String> linha = new ArrayList<>();
        args.forEach((k, v) -> linha.add("--" + k + "=" + v));
        Class<?>[] fontes = new Class<?>[extras.length + 1];
        fontes[0] = aluno.ArenaApplication.class;
        System.arraycopy(extras, 0, fontes, 1, extras.length);
        ConfigurableApplicationContext ctx = new SpringApplication(fontes).run(linha.toArray(String[]::new));
        return new Ligado(ctx);
    }

    /** A Arena em Spring ligada; o contexto fica à mão para os testes que olham por dentro. */
    public record Ligado(ConfigurableApplicationContext contexto) implements Servidor {
        public String url() {
            return "http://localhost:" + contexto.getEnvironment().getProperty("local.server.port");
        }

        public <T> T bean(Class<T> tipo) {
            return contexto.getBean(tipo);
        }

        public void close() {
            contexto.close();
        }
    }
}
