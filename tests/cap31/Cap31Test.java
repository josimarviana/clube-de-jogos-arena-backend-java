package cap31;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 31: publicação, logs e métricas. /actuator/health é aberto e diz só UP; as métricas pedem admin e trazem
 * arena.partidas.ao.vivo e arena.conexoes; cada pedido vira uma linha de log com o caminho, o status, o tempo e
 * quem pediu, também os recusados na porta. Senha, token e o que vem depois do "?" não aparecem no log.
 * O logger dos pedidos se chama arena.pedidos.
 * Os testes de arquivo leem o compose.nuvem.yaml, que se soma ao compose.yaml do cap. 29, e o
 * .github/workflows/vigia.yml, que pergunta de fora se a Arena responde.
 */
class Cap31Test {

    static Servidores.Ligado arena;
    static String nomeDaAdmin = "diretora_" + Long.toString(System.nanoTime() % 1_000_000, 36);
    static Cliente admin;

    @BeforeAll
    static void ligar() {
        // os testes deixam o log em WARN; aqui o log dos pedidos (arena.pedidos) volta para INFO
        arena = Servidores.spring("arena.admins=" + nomeDaAdmin, "logging.level.arena.pedidos=INFO");
        admin = Cliente.jogadorComApelidoExato(arena.url(), nomeDaAdmin);
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static double aoVivo() {
        return medida("arena.partidas.ao.vivo");
    }

    static double medida(String nome) {
        Resposta r = admin.get("/actuator/metrics/" + nome);
        assertEquals(200, r.status(), r::toString);
        JsonNode medidas = r.json().get("measurements");
        return medidas.get(0).get("value").asDouble();
    }

    /** Roda o trecho guardando tudo o que sai no console (onde o Spring escreve o log). */
    static String logDe(Callable<?> trecho) throws Exception {
        PrintStream antes = System.out;
        ByteArrayOutputStream guardado = new ByteArrayOutputStream();
        PrintStream duplo = new PrintStream(new java.io.OutputStream() {
            @Override
            public void write(int b) {
                guardado.write(b);
                antes.write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                guardado.write(b, off, len);
                antes.write(b, off, len);
            }
        }, true, StandardCharsets.UTF_8);
        System.setOut(duplo);
        try {
            trecho.call();
            Thread.sleep(200);
        } finally {
            System.setOut(antes);
        }
        return guardado.toString(StandardCharsets.UTF_8);
    }

    @Test
    void aSaudeEAbertaEDizUp() {
        Resposta r = Cliente.anonimo(arena.url()).get("/actuator/health");
        assertEquals(200, r.status());
        assertEquals("UP", r.texto("status"));
    }

    @Test
    void asMetricasSaoSoParaAdmin() {
        assertEquals(401, Cliente.anonimo(arena.url()).get("/actuator/metrics").status());
        assertEquals(403, Cliente.jogador(arena.url(), "ana").get("/actuator/metrics").status());
        assertEquals(200, admin.get("/actuator/metrics").status());
    }

    @Test
    void aMetricaContaAsPartidasAoVivo() {
        double antes = aoVivo();
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        String id1 = Partidas.damas(ana, beto);
        String id2 = Partidas.xadrez(ana, beto);
        assertEquals(antes + 2, aoVivo(), 0.0);
        assertEquals(200, beto.post("/api/v1/partidas/" + id1 + "/abandono", null).status());
        assertEquals(antes + 1, aoVivo(), 0.0, "a partida que acabou sai da conta");
        assertEquals(200, beto.post("/api/v1/partidas/" + id2 + "/abandono", null).status());
        assertEquals(antes, aoVivo(), 0.0);
    }

    @Test
    void cadaPedidoViraUmaLinhaDeLogSemSenhaNemToken() throws Exception {
        String[] token = new String[1];
        String apelido = "logado_" + Long.toString(System.nanoTime() % 1_000_000, 36);
        String senha = "minha-senha-secreta-31";
        String log = logDe(() -> {
            Cliente anonimo = Cliente.anonimo(arena.url());
            assertEquals(201, anonimo.post("/api/v1/jogadores",
                    "{\"apelido\":\"" + apelido + "\",\"email\":\"" + apelido + "@clube.test\",\"senha\":\"" + senha + "\"}").status());
            Resposta entrada = anonimo.post("/api/v1/sessoes", "{\"apelido\":\"" + apelido + "\",\"senha\":\"" + senha + "\"}");
            assertEquals(200, entrada.status());
            token[0] = entrada.texto("token");
            assertEquals(401, anonimo.post("/api/v1/sessoes", "{\"apelido\":\"" + apelido + "\",\"senha\":\"errada-" + senha + "\"}").status());
            Partidas.contraComputador(Cliente.jogador(arena.url(), "ana"));
            return null;
        });
        assertFalse(log.contains(senha), "a senha apareceu no log");
        assertFalse(log.contains(token[0]), "o token apareceu no log");
        assertFalse(log.contains(token[0].substring(0, 20)), "um pedaço do token apareceu no log");
        assertTrue(log.lines().anyMatch(l -> l.contains("/api/v1/sessoes") && l.contains("200")),
                "falta a linha de log do pedido de entrada, com o caminho e o status");
        assertTrue(log.lines().anyMatch(l -> l.contains("/api/v1/partidas") && l.contains("201")),
                "falta a linha de log da partida criada");
    }

    @Test
    void aSaudeNaoContaDetalhes() {
        Resposta r = Cliente.anonimo(arena.url()).get("/actuator/health");
        assertFalse(r.toString().contains("components") || r.toString().contains("database"),
                "quem está de fora só precisa saber se a Arena está de pé: " + r);
    }

    @Test
    void oRestoDoActuatorNaoSaiNemParaAdmin() {
        for (String caminho : List.of("env", "heapdump", "configprops", "loggers"))
            assertEquals(404, admin.get("/actuator/" + caminho).status(),
                    "/actuator/" + caminho + " mostra o que a Arena tem por dentro; exponha só health e metrics");
    }

    @Test
    void aMetricaContaAsTelasLigadas() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        double antes = medida("arena.conexoes");
        WebSocket tela = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create(arena.url().replace("http:", "ws:") + "/ws/partidas/" + id), new WebSocket.Listener() { })
                .get();
        espera("a tela ligada entra na conta", () -> medida("arena.conexoes") == antes + 1);
        tela.sendClose(WebSocket.NORMAL_CLOSURE, "").get();
        espera("a tela desligada sai da conta", () -> medida("arena.conexoes") == antes);
    }

    static void espera(String oQue, Callable<Boolean> aconteceu) throws Exception {
        for (int i = 0; i < 50; i++) {
            if (aconteceu.call()) return;
            Thread.sleep(100);
        }
        assertTrue(aconteceu.call(), oQue);
    }

    /** A linha do pedido, sem a hora e o resto que o Spring põe na frente. */
    static String linha(String log, String caminho) {
        return log.lines().filter(l -> l.contains("arena.pedidos") && l.contains(caminho)).reduce((a, b) -> b)
                .orElseThrow(() -> new AssertionError("falta no log a linha de " + caminho));
    }

    @Test
    void aLinhaDizQuemPediuEQuantoDemorou() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String[] id = new String[1];
        String log = logDe(() -> id[0] = Partidas.contraComputador(ana));
        String linha = linha(log, "/api/v1/partidas");
        assertTrue(linha.contains("quem=" + ana.codigo()), "de quem é o pedido? " + linha);
        assertTrue(linha.matches(".*\\b\\d+ms\\b.*"), "quanto demorou? " + linha);
    }

    @Test
    void oRecusadoNaPortaTambemApareceNoLog() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String log = logDe(() -> {
            assertEquals(401, Cliente.anonimo(arena.url()).post("/api/v1/partidas", "{\"jogo\":\"damas\"}").status());
            assertEquals(403, ana.post("/api/v1/torneios", "{}").status());
            return null;
        });
        assertTrue(linha(log, "/api/v1/partidas").contains(" 401 "), "o 401 da Segurança: " + linha(log, "/api/v1/partidas"));
        String proibido = linha(log, "/api/v1/torneios");
        assertTrue(proibido.contains(" 403 ") && proibido.contains(ana.codigo()), "o 403, com o código de quem pediu: " + proibido);
    }

    @Test
    void oQueVemDepoisDaInterrogacaoNaoVaiParaOLog() throws Exception {
        String log = logDe(() -> Cliente.anonimo(arena.url()).get("/api/v1/partidas?token=nao-me-anote-31"));
        assertTrue(linha(log, "/api/v1/partidas").contains(" 200 "));
        assertFalse(log.contains("nao-me-anote-31"), "alguém pode pôr um token no endereço: " + log);
    }

    // ------------------------------------------------------------------ os arquivos

    static final Path RAIZ = Path.of(System.getProperty("arena.raiz", "."));

    @SuppressWarnings("unchecked")
    static Map<String, Object> mapa(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    static Map<String, Object> yaml(String arquivo) throws IOException {
        Path p = RAIZ.resolve(arquivo);
        assertTrue(Files.exists(p), "falta o " + arquivo);
        return mapa(new Yaml().load(Files.readString(p)));
    }

    static List<String> lista(Object o) {
        List<String> r = new ArrayList<>();
        if (o instanceof Collection<?> c) for (Object x : c) r.add(String.valueOf(x));
        return r;
    }

    static Map<String, Object> servicosDaNuvem() throws IOException {
        return mapa(yaml("compose.nuvem.yaml").get("services"));
    }

    /** O serviço que recebe quem vem da internet: o que abre a 443. */
    static Map<String, Object> porta() throws IOException {
        for (Object s : servicosDaNuvem().values())
            if (lista(mapa(s).get("ports")).stream().anyMatch(p -> p.matches("(.*:)?443:\\d+"))) return mapa(s);
        throw new AssertionError("nenhum serviço do compose.nuvem.yaml abre a porta 443, a do HTTPS");
    }

    @Test
    void naNuvemSoAPortaDoHttpsFicaAberta() throws IOException {
        List<String> abertas = lista(porta().get("ports"));
        assertTrue(abertas.stream().anyMatch(p -> p.matches("(.*:)?80:\\d+")),
                "a 80 serve para provar que o domínio é nosso e para mandar quem chega para o https: " + abertas);
        for (String s : List.of("arena", "banco"))
            assertTrue(lista(mapa(servicosDaNuvem().get(s)).get("ports")).isEmpty(),
                    "na nuvem, o serviço " + s + " não abre porta para fora");
    }

    @Test
    void oCertificadoSobreviveAoConteinerEODominioVemDeFora() throws IOException {
        List<String> volumes = lista(porta().get("volumes"));
        assertTrue(volumes.stream().anyMatch(v -> mapaTem(v.split(":")[0])),
                "sem volume com nome, cada troca do contêiner pede um certificado novo, e há limite: " + volumes);
        assertTrue(String.valueOf(porta()).contains("${ARENA_DOMINIO"), "o domínio vem do .env");
        String imagem = String.valueOf(porta().get("image"));
        assertTrue(imagem.contains(":") && !imagem.endsWith(":latest"), "a imagem da porta com versão: " + imagem);
    }

    static boolean mapaTem(String volume) {
        try {
            return mapa(yaml("compose.nuvem.yaml").get("volumes")).containsKey(volume);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Test
    void oLogTemTamanhoMaximo() throws IOException {
        Map<String, Object> opcoes = mapa(mapa(mapa(servicosDaNuvem().get("arena")).get("logging")).get("options"));
        assertTrue(opcoes.containsKey("max-size") && opcoes.containsKey("max-file"),
                "sem limite, o log cresce até encher o disco, e o banco para: " + opcoes);
    }

    @Test
    void oVigiaPerguntaDeForaComPrazoESemEsconderAFalha() throws IOException {
        Map<String, Object> y = yaml(".github/workflows/vigia.yml");
        Object on = y.containsKey("on") ? y.get("on") : ((Map<?, ?>) y).get(Boolean.TRUE);
        assertTrue(mapa(on).containsKey("schedule"), "o vigia roda de tempos em tempos (schedule)");
        String comando = "";
        for (Object job : mapa(y.get("jobs")).values()) {
            assertTrue(mapa(job).containsKey("timeout-minutes"), "o vigia também tem prazo");
            assertFalse(String.valueOf(job).contains("continue-on-error"), "o vermelho é o aviso; não o esconda");
            if (mapa(job).get("steps") instanceof List<?> passos)
                for (Object p : passos) comando += mapa(p).getOrDefault("run", "") + "\n";
        }
        assertTrue(comando.contains("/actuator/health"), "a pergunta é /actuator/health: " + comando);
        assertTrue(comando.matches("(?s).*curl .*(--fail|\\s-\\w*f).*"), "sem --fail, um 503 sai como zero: " + comando);
        assertTrue(comando.matches("(?s).*(--max-time|\\s-m\\s).*"),
                "sem prazo, o vigia fica pendurado junto com a Arena: " + comando);
        assertFalse(comando.contains("|| true"), "o vermelho é o aviso; não o esconda");
    }
}
