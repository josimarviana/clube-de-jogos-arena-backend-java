package cap29;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.ComposeContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.yaml.snakeyaml.Yaml;

/**
 * Cap. 29: Docker e Compose. Na raiz do projeto: um Dockerfile em dois estágios (compila com JDK, roda com JRE e
 * sem root), um .dockerignore e um compose.yaml com dois serviços, "banco" (PostgreSQL) e "arena".
 * Os testes de arquivo rodam sempre. O de subir tudo com docker compose só roda onde há Docker
 * (no GitHub Actions há); sem Docker ele é pulado, e o motivo aparece no relatório.
 */
class Cap29Test {

    static final Path RAIZ = Path.of(System.getProperty("arena.raiz", "."));

    static String ler(String arquivo) throws IOException {
        Path p = RAIZ.resolve(arquivo);
        assertTrue(Files.exists(p), "falta o " + arquivo + " na raiz do projeto");
        return Files.readString(p);
    }

    static List<String> linhasSemComentario(String texto) {
        return texto.lines().map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> servicos() throws IOException {
        Map<String, Object> compose = new Yaml().load(ler("compose.yaml"));
        assertNotNull(compose.get("services"), "o compose.yaml precisa de services");
        return (Map<String, Object>) compose.get("services");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> servico(String nome) throws IOException {
        Object s = servicos().get(nome);
        assertNotNull(s, "falta o serviço " + nome + " no compose.yaml");
        return (Map<String, Object>) s;
    }

    @Test
    void oDockerfileTemDoisEstagiosEOUltimoRodaComJreSemRoot() throws IOException {
        List<String> linhas = linhasSemComentario(ler("Dockerfile"));
        List<String> froms = linhas.stream().filter(l -> l.toUpperCase().startsWith("FROM ")).toList();
        assertTrue(froms.size() >= 2, "dois estágios: um compila, outro roda");
        assertTrue(froms.get(0).contains("21"), "a compilação usa o Java 21: " + froms.get(0));
        String ultimo = froms.get(froms.size() - 1);
        assertTrue(ultimo.contains("jre") && ultimo.contains("21"), "a imagem final leva só o JRE 21: " + ultimo);
        int inicioDoUltimo = linhas.indexOf(ultimo);
        List<String> doUltimo = linhas.subList(inicioDoUltimo, linhas.size());
        assertTrue(doUltimo.stream().anyMatch(l -> l.toUpperCase().startsWith("COPY --FROM=")),
                "o estágio final copia o jar do estágio de compilação");
        assertTrue(doUltimo.stream().anyMatch(l -> l.toUpperCase().startsWith("USER ") && !l.endsWith(" root")),
                "a Arena não roda como root");
        assertTrue(linhas.stream().anyMatch(l -> l.toUpperCase().startsWith("EXPOSE") && l.contains("8080")));
    }

    @Test
    void nenhumSegredoFicaEscritoNaImagem() throws IOException {
        String dockerfile = ler("Dockerfile");
        assertFalse(dockerfile.contains("ARENA_JWT_SEGREDO"), "o segredo dos tokens entra na hora de rodar, não na imagem");
        assertFalse(dockerfile.toLowerCase().contains("password"), "nada de senha no Dockerfile");
    }

    @Test
    void oDockerignoreDeixaDeForaOQueNaoVaiParaAImagem() throws IOException {
        List<String> linhas = linhasSemComentario(ler(".dockerignore"));
        assertTrue(linhas.stream().anyMatch(l -> l.startsWith("target")), "target/ fica de fora");
        assertTrue(linhas.stream().anyMatch(l -> l.startsWith(".git")), ".git fica de fora");
    }

    @Test
    @SuppressWarnings("unchecked")
    void oComposeSobeOBancoPrimeiroEAArenaDepoisQueEleResponde() throws IOException {
        Map<String, Object> banco = servico("banco");
        assertTrue(String.valueOf(banco.get("image")).startsWith("postgres"), "o banco é o PostgreSQL");
        assertNotNull(banco.get("healthcheck"), "o banco diz quando está pronto (healthcheck)");
        Map<String, Object> arena = servico("arena");
        assertNotNull(arena.get("build"), "a arena é construída do Dockerfile");
        Object depende = arena.get("depends_on");
        assertTrue(depende instanceof Map, "depends_on com condição, não só a lista");
        Map<String, Object> doBanco = (Map<String, Object>) ((Map<String, Object>) depende).get("banco");
        assertEquals("service_healthy", doBanco.get("condition"), "a arena espera o banco ficar saudável");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aArenaDoComposeUsaOPerfilPostgresEOSegredoVemDeFora() throws IOException {
        Object ambiente = servico("arena").get("environment");
        Map<String, Object> env;
        if (ambiente instanceof Map) env = (Map<String, Object>) ambiente;
        else {
            env = new java.util.HashMap<>();
            for (Object o : (List<Object>) ambiente) {
                String[] kv = String.valueOf(o).split("=", 2);
                env.put(kv[0], kv.length > 1 ? kv[1] : "");
            }
        }
        assertEquals("postgres", String.valueOf(env.get("SPRING_PROFILES_ACTIVE")));
        String segredo = String.valueOf(env.get("ARENA_JWT_SEGREDO"));
        assertTrue(segredo.startsWith("${ARENA_JWT_SEGREDO"), "o segredo vem da variável de quem roda, não do arquivo: " + segredo);
    }

    // ------------------------------------------------------------------ subir de verdade

    static boolean dockerPronto() {
        if (!new File(RAIZ.toFile(), "student-engine").isDirectory()) return false;
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable e) {
            return false;
        }
    }

    @Test
    @EnabledIf("dockerPronto")
    void aArenaSobeDoZeroComDockerComposeEResponde() {
        try (ComposeContainer compose = new ComposeContainer(RAIZ.resolve("compose.yaml").toFile())
                .withRemoveVolumes(true)
                .withBuild(true)
                .withEnv("ARENA_JWT_SEGREDO", "segredo-do-teste-do-capitulo-29-com-mais-de-32-letras")
                .withExposedService("arena", 8080,
                        Wait.forHttp("/api/v1/torneios").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(10)))) {
            compose.start();
            String url = "http://" + compose.getServiceHost("arena", 8080) + ":" + compose.getServicePort("arena", 8080);
            Cliente ana = Cliente.jogador(url, "ana");
            String id = Partidas.contraComputador(ana);
            assertEquals(200, ana.get("/api/v1/partidas/" + id).status());
            assertEquals(200, Cliente.anonimo(url).get("/api/v1/ranking?jogo=damas").status());
        }
    }
}
