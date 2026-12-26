package cap29;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import org.testcontainers.containers.ContainerState;
import org.testcontainers.containers.wait.strategy.Wait;
import org.yaml.snakeyaml.Yaml;

/**
 * Cap. 29: Docker e Compose. Na raiz do projeto: um Dockerfile em dois estágios (compila com JDK, roda com JRE e
 * sem root), um .dockerignore e um compose.yaml com dois serviços, "banco" (PostgreSQL) e "arena".
 * Os testes de arquivo rodam sempre. O de subir tudo com docker compose só roda onde há Docker
 * (no GitHub Actions há); sem Docker ele é pulado, e o motivo aparece no relatório.
 * Ele passa as senhas e a porta pelas variáveis ARENA_BANCO_SENHA, ARENA_JWT_SEGREDO e ARENA_PORTA.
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
    void aArenaEhOProcessoPrincipalERecebeOPedidoDeParar() throws IOException {
        List<String> linhas = linhasSemComentario(ler("Dockerfile"));
        String partida = linhas.stream().filter(l -> l.toUpperCase().matches("(ENTRYPOINT|CMD)\\b.*"))
                .reduce((a, b) -> b).orElse("");
        String comando = partida.replaceFirst("^\\S+\\s*", "");
        assertTrue(comando.startsWith("[") || comando.startsWith("exec "),
                "na forma de texto quem recebe o aviso de parar é o sh, e a Arena é derrubada: " + partida);
    }

    @Test
    void oDockerignoreDeixaDeForaOQueNaoVaiParaAImagem() throws IOException {
        List<String> linhas = linhasSemComentario(ler(".dockerignore"));
        assertTrue(linhas.stream().anyMatch(l -> l.startsWith("target")), "target/ fica de fora");
        assertTrue(linhas.stream().anyMatch(l -> l.startsWith(".git")), ".git fica de fora");
        assertTrue(linhas.contains(".env"), "o .env, com as senhas, fica de fora da imagem");
    }

    @Test
    void oEnvNaoVaiParaOGit() throws IOException {
        assertTrue(linhasSemComentario(ler(".gitignore")).contains(".env"), "o .env, com as senhas, fica de fora do Git");
    }

    @Test
    void todaImagemTemVersaoEscrita() throws IOException {
        List<String> imagens = new java.util.ArrayList<>(linhasSemComentario(ler("Dockerfile")).stream()
                .filter(l -> l.toUpperCase().startsWith("FROM ")).map(l -> l.split("\\s+")[1]).toList());
        imagens.add(String.valueOf(servico("banco").get("image")));
        for (String i : imagens)
            assertTrue(i.contains(":") && !i.endsWith(":latest"), "sem versão, a imagem muda sozinha um dia: " + i);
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
    void aPerguntaDeSaudePassaPelaRede() throws IOException {
        Object teste = ((Map<String, Object>) servico("banco").get("healthcheck")).get("test");
        String comando = teste instanceof List<?> l ? String.join(" ", l.stream().map(String::valueOf).toList())
                : String.valueOf(teste);
        assertTrue(!comando.contains("pg_isready") || comando.matches(".*(\\s-h|--host).*"),
                "sem -h, o pg_isready responde sim ao banco provisório da primeira vez, que ainda vai desligar: " + comando);
    }

    @Test
    void oBancoGuardaTudoNumVolumeComNome() throws IOException {
        Object volumes = servico("banco").get("volumes");
        assertTrue(volumes instanceof List<?> l && !l.isEmpty(), "sem volume, os dados somem com o contêiner");
        String nome = ((List<?>) volumes).stream().map(String::valueOf)
                .filter(v -> v.contains("/var/lib/postgresql/data")).findFirst().orElse("").split(":")[0];
        Map<String, Object> compose = new Yaml().load(ler("compose.yaml"));
        assertTrue(compose.get("volumes") instanceof Map<?, ?> m && m.containsKey(nome),
                "o volume do banco tem nome, declarado em volumes: '" + nome + "'");
    }

    @Test
    void aArenaProcuraOBancoPeloNomeDoServico() throws IOException {
        String url = String.valueOf(ambiente("arena").get("ARENA_BANCO_URL"));
        assertTrue(url.contains("//banco"), "dentro do contêiner, localhost é o próprio contêiner: " + url);
    }

    @Test
    void aSenhaDoBancoVemDeForaEEhAMesmaNosDois() throws IOException {
        String doBanco = String.valueOf(ambiente("banco").get("POSTGRES_PASSWORD"));
        assertTrue(doBanco.startsWith("${"), "a senha vem de uma variável, não do arquivo: " + doBanco);
        assertEquals(doBanco, String.valueOf(ambiente("arena").get("ARENA_BANCO_SENHA")));
    }

    /** O environment de um serviço, escrito como mapa ou como lista de NOME=valor. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> ambiente(String nome) throws IOException {
        Object ambiente = servico(nome).get("environment");
        assertNotNull(ambiente, "falta o environment do serviço " + nome);
        if (ambiente instanceof Map) return (Map<String, Object>) ambiente;
        Map<String, Object> env = new java.util.HashMap<>();
        for (Object o : (List<Object>) ambiente) {
            String[] kv = String.valueOf(o).split("=", 2);
            env.put(kv[0], kv.length > 1 ? kv[1] : "");
        }
        return env;
    }

    @Test
    void aArenaDoComposeUsaOPerfilPostgresEOSegredoVemDeFora() throws IOException {
        Map<String, Object> env = ambiente("arena");
        assertEquals("postgres", String.valueOf(env.get("SPRING_PROFILES_ACTIVE")));
        String segredo = String.valueOf(env.get("ARENA_JWT_SEGREDO"));
        assertTrue(segredo.startsWith("${ARENA_JWT_SEGREDO"), "o segredo vem da variável de quem roda, não do arquivo: " + segredo);
        assertFalse(segredo.contains(":-"), "um segredo de reserva, escrito no arquivo, todo mundo lê: " + segredo);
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
    void aArenaSobeDoZeroGuardaAPartidaEVoltaDepoisDeDesligada() throws Exception {
        try (ComposeContainer compose = new ComposeContainer(RAIZ.resolve("compose.yaml").toFile())
                .withRemoveVolumes(true)
                .withRemoveImages(ComposeContainer.RemoveImages.LOCAL)
                .withBuild(true)
                .withEnv("ARENA_JWT_SEGREDO", "segredo-do-teste-do-capitulo-29-com-mais-de-32-letras")
                .withEnv("ARENA_BANCO_SENHA", "senha-do-teste-do-capitulo-29")
                .withEnv("ARENA_PORTA", "0")
                .withEnv("ARENA_IMAGEM", "arena-do-teste")     // cap. 30: não troca a imagem de quem já usa a Arena
                .withExposedService("arena", 8080,
                        Wait.forHttp("/api/v1/torneios").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(3)))) {
            compose.start();
            String url = "http://" + compose.getServiceHost("arena", 8080) + ":" + compose.getServicePort("arena", 8080);
            Cliente ana = Cliente.jogador(url, "ana");
            String id = Partidas.contraComputador(ana);
            assertEquals(200, ana.get("/api/v1/partidas/" + id).status());
            assertEquals(200, Cliente.anonimo(url).get("/api/v1/ranking?jogo=damas").status());

            ContainerState arena = compose.getContainerByServiceName("arena").orElseThrow();
            assertNotEquals("0", arena.execInContainer("id", "-u").getStdout().strip(), "a Arena não roda como root");

            var docker = DockerClientFactory.instance().client();
            docker.stopContainerCmd(arena.getContainerId()).exec();
            assertEquals(143, docker.inspectContainerCmd(arena.getContainerId()).exec().getState().getExitCodeLong(),
                    "143 é quem fechou quando pediram; 137 é quem foi derrubado");
            docker.startContainerCmd(arena.getContainerId()).exec();
            esperar(url);
            assertEquals(200, ana.get("/api/v1/partidas/" + id).status(), "a partida continua lá");
            Partidas.contraComputador(ana);     // o token de antes continua valendo: o segredo é o mesmo
        }
    }

    static void esperar(String url) throws InterruptedException {
        for (int i = 0; i < 240; i++) {
            try {
                if (Cliente.anonimo(url).get("/api/v1/torneios").status() == 200) return;
            } catch (RuntimeException | Error aindaNao) {
                // a porta ainda não abriu
            }
            Thread.sleep(250);
        }
        throw new AssertionError("a Arena não voltou em um minuto");
    }
}
