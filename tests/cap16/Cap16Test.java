package cap16;

import static apoio.Partidas.confereProblema;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.ArenaCompartilhada;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cap. 16, projeto do curso I: partidas inteiras entre duas contas, só pela API.
 * Uma partida só termina quando os dois lados sabem: o fim é um evento (contracts/openapi.yaml, Evento),
 * com a situação dentro, e continua lá para quem chega depois ou volta de um reinício.
 */
class Cap16Test {

    static final ArenaCompartilhada ARENA = new ArenaCompartilhada();
    static Servidores.Ligado paciente;
    static final String[] MATE_DO_LOUCO = {"f2 f3", "e7 e5", "g2 g4", "d8 h4"};

    Cliente ana;
    Cliente beto;

    @BeforeEach
    void duasContas() {
        ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        beto = Cliente.jogador(ARENA.ligado().url(), "beto");
    }

    @AfterAll
    static void desligar() {
        ARENA.desligarDeVez();
        if (paciente != null) paciente.close();
        paciente = null;
    }

    /** Uma Arena que espera 20 s, para os testes que medem se a resposta veio logo. */
    static Servidores.Ligado paciente() {
        if (paciente == null) paciente = Servidores.spring("arena.espera=PT20S");
        return paciente;
    }

    // ---- normais

    @Test
    void umaPartidaInteiraDeDamasEntreDuasContas() {
        String id = Partidas.damas(ana, beto);
        Cliente[] assentos = {ana, beto};
        int numero = 0;
        JsonNode partida = ver(ana, id);
        while (!partida.get("situacao").get("terminou").asBoolean()) {
            assertTrue(numero < 400, "a partida não acabou em 400 lances");
            Cliente quem = assentos[partida.get("estado").get("vez").asInt()];
            JsonNode legais = quem.get("/api/v1/partidas/" + id + "/lances-legais").json();
            JsonNode escolhido = legais.get(numero % legais.size());
            Resposta r = quem.post("/api/v1/partidas/" + id + "/lances", "{\"numero\":" + (numero + 1) + ",\"lance\":" + escolhido + "}");
            assertEquals(201, r.status(), r::toString);
            numero++;
            partida = ver(ana, id);
        }
        assertEquals(numero, partida.get("numero").asInt(), "numero conta os lances; o fim não é lance");
        assertEquals("regras", partida.get("situacao").get("motivo").asString());
        assertEquals(numero, ana.get("/api/v1/partidas/" + id + "/lances").json().size());
        assertEquals(partida.get("situacao"), fimPara(beto, id).get("situacao"), "os dois lados leem o mesmo fim");
        confereNumeracao(eventos(beto, id, 0), numero + 1);
    }

    @Test
    void oMateNoXadrezAvisaQuemPerdeu() {
        String id = Partidas.xadrez(ana, beto);
        mateDoLouco(ana, beto, id);
        JsonNode fim = fimPara(ana, id);
        assertEquals("regras", fim.get("situacao").get("motivo").asString());
        assertEquals("[1]", fim.get("situacao").get("vencedores").toString(), "as pretas (assento 1) deram o mate");
        assertEquals(5, fim.get("numero").asInt(), "quatro lances e o fim");
    }

    @Test
    void aPartidaAcabadaApareceNaListaDosDoisComOVencedor() {
        String id = Partidas.damas(ana, beto);
        abandona(beto, id);
        for (Cliente c : List.of(ana, beto)) {
            JsonNode lista = c.get("/api/v1/partidas?jogador=" + c.apelido() + "&emAndamento=false").json();
            assertEquals(1, lista.size());
            assertEquals(id, lista.get(0).get("id").asString());
            assertEquals("[0]", lista.get(0).get("situacao").get("vencedores").toString(), "lista vazia seria empate");
        }
    }

    // ---- limites

    @Test
    void quemEsperaOLanceRecebeOFim() throws Exception {
        Cliente c = Cliente.jogador(paciente().url(), "carla");
        Cliente d = Cliente.jogador(paciente().url(), "dani");
        String id = Partidas.damas(c, d);
        jogar(c, id, 1, "23-19");
        CompletableFuture<JsonNode> espera = CompletableFuture.supplyAsync(() -> eventos(c, id, 1));
        Thread.sleep(300);   // a Carla já está esperando quando a Dani desiste
        abandona(d, id);
        JsonNode chegou;
        try {
            chegou = espera.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new AssertionError("o fim não acordou quem esperava");
        }
        assertEquals(1, chegou.size(), "a espera da Carla acabou sem o fim: " + chegou);
        assertEquals("fim", chegou.get(0).get("tipo").asString());
        assertEquals(2, chegou.get(0).get("numero").asInt());
        assertEquals("abandono", chegou.get(0).get("situacao").get("motivo").asString());
        assertEquals("[0]", chegou.get(0).get("situacao").get("vencedores").toString());
    }

    @Test
    void naPartidaEncerradaARespostaVemNaHora() {
        Cliente c = Cliente.jogador(paciente().url(), "carla");
        String id = Partidas.damas(c, Cliente.jogador(paciente().url(), "dani"));
        abandona(c, id);
        long antes = System.nanoTime();
        assertEquals(0, eventos(c, id, 1).size(), "não há nada depois do fim");
        long segundos = (System.nanoTime() - antes) / 1_000_000_000;
        assertTrue(segundos < 10, "esperou " + segundos + " s por um lance que não virá");
    }

    @Test
    void oFimContinuaLaDepoisDoReinicio() {
        String url = "spring.datasource.url=jdbc:h2:mem:cap16" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        Cliente c;
        Cliente d;
        String mate;
        String abandonada;
        String corre;
        try (var antes = Servidores.spring(url)) {
            c = Cliente.jogador(antes.url(), "carla");
            d = Cliente.jogador(antes.url(), "dani");
            mate = Partidas.xadrez(c, d);
            mateDoLouco(c, d, mate);
            abandonada = Partidas.damas(c, d);
            jogar(c, abandonada, 1, "23-19");
            abandona(c, abandonada);
            corre = Partidas.damas(c, d);
        }
        try (var depois = Servidores.spring(url)) {
            Cliente d2 = Cliente.deNovo(depois.url(), d);
            JsonNode porMate = fimPara(d2, mate);
            assertEquals(5, porMate.get("numero").asInt());
            assertEquals("[1]", porMate.get("situacao").get("vencedores").toString());
            JsonNode porAbandono = fimPara(d2, abandonada);
            assertEquals(2, porAbandono.get("numero").asInt());
            assertEquals("abandono", porAbandono.get("situacao").get("motivo").asString());
            assertEquals("[1]", porAbandono.get("situacao").get("vencedores").toString());
            assertEquals(0, eventos(d2, corre, 0).size(), "a partida que corre não ganha um fim");
        }
    }

    @Test
    void oMotivoEUmDosDoContrato() throws Exception {
        JsonNode contrato = JsonMapper.builder().build().readTree(Files.readString(Path.of("contracts/arena.schema.json")));
        List<String> motivos = new ArrayList<>();
        for (JsonNode m : contrato.get("$defs").get("Situacao").get("properties").get("motivo").get("enum")) motivos.add(m.asString());
        String id = Partidas.damas(ana, beto);
        abandona(ana, id);
        String corre = Partidas.damas(ana, beto);
        List<JsonNode> situacoes = new ArrayList<>(List.of(ver(beto, id).get("situacao"), ver(beto, corre).get("situacao"),
                fimPara(beto, id).get("situacao")));
        for (JsonNode p : beto.get("/api/v1/partidas?jogador=" + beto.apelido()).json()) situacoes.add(p.get("situacao"));
        assertEquals(5, situacoes.size());
        for (JsonNode s : situacoes)
            assertTrue(!s.has("motivo") || motivos.contains(s.get("motivo").asString()), s + " não usa um motivo de " + motivos);
    }

    // ---- inválidos

    @Test
    void depoisDoFimNadaMuda() {
        String id = Partidas.xadrez(ana, beto);
        mateDoLouco(ana, beto, id);
        confereProblema(xadrez(ana, id, 5, "a2 a3"), 409);
        confereProblema(ana.post("/api/v1/partidas/" + id + "/abandono", null), 409);
        confereProblema(beto.post("/api/v1/partidas/" + id + "/abandono", null), 409);
        assertEquals(0, ana.get("/api/v1/partidas/" + id + "/lances-legais").json().size());
        confereNumeracao(eventos(beto, id, 0), 5);
        assertEquals("[1]", ver(ana, id).get("situacao").get("vencedores").toString(), "o abandono tardio não troca o vencedor");
    }

    @Test
    void osErrosNoMeioNaoDeixamBuracoNosEventos() {
        Cliente estranho = Cliente.jogador(ARENA.ligado().url(), "davi");
        String id = Partidas.damas(ana, beto);
        jogar(ana, id, 1, "23-19");
        confereProblema(Partidas.damas(ana, id, 1, "23-19"), 409);        // o número já foi
        confereProblema(Partidas.damas(ana, id, 2, "22-18"), 409);        // fora da vez
        confereProblema(Partidas.damas(beto, id, 3, "9-14"), 400);        // pulou um número
        confereProblema(Partidas.damas(beto, id, 2, "9-18"), 422);        // lance ilegal
        confereProblema(Partidas.damas(estranho, id, 2, "9-14"), 403);    // não joga esta partida
        confereProblema(estranho.post("/api/v1/partidas/" + id + "/abandono", null), 403);
        jogar(beto, id, 2, "9-14");
        abandona(ana, id);
        confereNumeracao(eventos(beto, id, 0), 3);
    }

    // ---- apoio

    static JsonNode ver(Cliente quem, String id) {
        Resposta r = quem.get("/api/v1/partidas/" + id);
        assertEquals(200, r.status(), r::toString);
        return r.json();
    }

    static JsonNode eventos(Cliente quem, String id, int depois) {
        Resposta r = quem.get("/api/v1/partidas/" + id + "/eventos?depois=" + depois);
        assertEquals(200, r.status(), r::toString);
        return r.json();
    }

    /** O último evento da partida, que tem de ser o fim, com a situação. */
    static JsonNode fimPara(Cliente quem, String id) {
        JsonNode todos = eventos(quem, id, 0);
        assertTrue(todos.size() > 0, "a partida acabou e não há evento nenhum");
        JsonNode ultimo = todos.get(todos.size() - 1);
        assertEquals("fim", ultimo.get("tipo").asString(), "a partida acabou, e " + quem.apelido() + " não recebeu o fim");
        assertNotNull(ultimo.get("situacao"), "o evento do fim traz a situação: " + ultimo);
        assertEquals(todos.size(), ver(quem, id).get("ultimoEvento").asInt(), "ultimoEvento conta o fim");
        return ultimo;
    }

    /** Os eventos vão de 1 a n, sem buraco, e só o último é o fim. */
    static void confereNumeracao(JsonNode eventos, int n) {
        assertEquals(n, eventos.size());
        for (int i = 0; i < n; i++) {
            assertEquals(i + 1, eventos.get(i).get("numero").asInt());
            assertEquals(i == n - 1 ? "fim" : "lance", eventos.get(i).get("tipo").asString());
        }
    }

    static void abandona(Cliente quem, String id) {
        Resposta r = quem.post("/api/v1/partidas/" + id + "/abandono", null);
        assertEquals(200, r.status(), r::toString);
    }

    static Resposta xadrez(Cliente quem, String id, int numero, String deEPara) {
        String[] casas = deEPara.split(" ");
        return quem.post("/api/v1/partidas/" + id + "/lances", "{\"numero\":" + numero
                + ",\"lance\":{\"jogo\":\"xadrez\",\"de\":\"" + casas[0] + "\",\"para\":\"" + casas[1] + "\"}}");
    }

    static void mateDoLouco(Cliente brancas, Cliente pretas, String id) {
        for (int i = 0; i < 4; i++) {
            Resposta r = xadrez(i % 2 == 0 ? brancas : pretas, id, i + 1, MATE_DO_LOUCO[i]);
            assertEquals(201, r.status(), r::toString);
        }
    }
}
