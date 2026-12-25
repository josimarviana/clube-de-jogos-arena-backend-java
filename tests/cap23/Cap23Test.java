package cap23;

import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.RelogioDeTeste;
import apoio.Resposta;
import apoio.Servidores;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 23: relógio e reconexão. A Arena pega a hora de um bean java.time.Clock (o teste põe um relógio que ele manda).
 * Com tempo esgotado, a partida acaba com motivo "tempo". Quem cai e volta recebe o estado e o que perdeu.
 */
@Timeout(30)
class Cap23Test {

    static Servidores.Ligado arena;
    static RelogioDeTeste relogio;

    Cliente ana;
    Cliente beto;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring(new Class<?>[] {RelogioDeTeste.Config.class});
        relogio = arena.bean(RelogioDeTeste.class);
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    @BeforeEach
    void doisJogadores() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
    }

    // ------------------------------------------------------------------ o tempo de cada um

    @Test
    void oRelogioSoAndaParaQuemEstaComAVez() {
        String id = comRelogio(ana, beto, 1, 0);
        relogio.avancar(Duration.ofSeconds(20));
        confereRelogio(ver(ana, id), 40_000, 60_000);
        jogar(ana, id, 1, "23-19");
        relogio.avancar(Duration.ofSeconds(5));
        confereRelogio(ver(beto, id), 40_000, 55_000);
    }

    @Test
    void oIncrementoEntraDepoisDoLance() {
        String id = comRelogio(ana, beto, 1, 5);
        relogio.avancar(Duration.ofSeconds(20));
        jogar(ana, id, 1, "23-19");
        confereRelogio(ver(ana, id), 45_000, 60_000);
    }

    @Test
    void oLanceAvisaQuantoRestaACadaUm() {
        String id = comRelogio(ana, beto, 1, 0);
        relogio.avancar(Duration.ofSeconds(7));
        JsonNode e = jogar(ana, id, 1, "23-19").json();
        confereRelogio(e, 53_000, 60_000);
    }

    @Test
    void lanceIlegalNaoMexeNoRelogio() {
        String id = comRelogio(ana, beto, 1, 5);
        relogio.avancar(Duration.ofSeconds(10));
        assertEquals(422, Partidas.damas(ana, id, 1, "23-14").status());
        relogio.avancar(Duration.ofSeconds(10));
        confereRelogio(ver(ana, id), 40_000, 60_000);
    }

    @Test
    void semRitmoNaoHaRelogio() {
        String id = Partidas.contraComputador(ana);
        relogio.avancar(Duration.ofHours(3));
        JsonNode p = ver(ana, id);
        assertFalse(p.get("situacao").get("terminou").asBoolean());
        assertTrue(p.get("relogio") == null || p.get("relogio").isNull());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"minutos\":0}", "{\"minutos\":-3}", "{\"minutos\":5,\"incrementoSegundos\":-1}"})
    void ritmoForaDoContrato(String ritmo) {
        Partidas.confereProblema(ana.post("/api/v1/partidas", "{\"jogo\":\"damas\",\"adversarios\":[\"" + beto.apelido()
                + "\"],\"ritmo\":" + ritmo + "}"), 400);
    }

    // ------------------------------------------------------------------ o tempo acaba

    @Test
    void tempoEsgotadoEncerraComMotivoTempo() {
        String id = comRelogio(ana, beto, 1, 0);
        jogar(ana, id, 1, "23-19");
        relogio.avancar(Duration.ofSeconds(61));
        confereFimPorTempo(ver(ana, id), 0);
    }

    @Test
    void ninguemPrecisaPerguntarParaOTempoAcabar() throws Exception {
        String id = comRelogio(ana, beto, 1, 0);
        jogar(ana, id, 1, "23-19");
        var plateia = CompletableFuture.supplyAsync(
                () -> beto.get("/api/v1/partidas/" + id + "/eventos?depois=1").json());
        Thread.sleep(200);                                     // já está esperando
        relogio.avancar(Duration.ofSeconds(61));
        JsonNode eventos = plateia.get(5, TimeUnit.SECONDS);
        assertEquals(1, eventos.size(), "o fim devia acordar quem espera, sem ninguém ter pedido nada");
        assertEquals("fim", eventos.get(0).get("tipo").asString());
        assertEquals("tempo", eventos.get(0).get("situacao").get("motivo").asString());
    }

    @Test
    void lanceAtrasadoNaoEntra() {
        String id = comRelogio(ana, beto, 1, 5);
        relogio.avancar(Duration.ofSeconds(60));
        Resposta r = Partidas.damas(ana, id, 1, "23-19");
        assertEquals(409, r.status(), r::toString);
        assertEquals("/erros/partida-encerrada", r.texto("type"));
        confereFimPorTempo(ver(ana, id), 1);
        assertEquals(0, ver(ana, id).get("numero").asInt());
    }

    @Test
    void depoisDoFimORelogioPara() {
        String id = comRelogio(ana, beto, 1, 0);
        relogio.avancar(Duration.ofSeconds(20));
        assertEquals(200, beto.post("/api/v1/partidas/" + id + "/abandono", "{}").status());
        JsonNode parado = ver(ana, id).get("relogio");
        relogio.avancar(Duration.ofMinutes(10));
        JsonNode p = ver(ana, id);
        assertEquals(parado, p.get("relogio"), "a partida acabou, e o relógio continuou");
        assertEquals("abandono", p.get("situacao").get("motivo").asString());
        assertEquals(0, p.get("situacao").get("vencedores").get(0).asInt());
    }

    // ------------------------------------------------------------------ cair e voltar

    @Test
    void quemReconectaRecebeOEstadoEOQuePerdeu() {
        String id = comRelogio(ana, beto, 5, 0);
        jogar(ana, id, 1, "23-19");
        int visto = ver(beto, id).get("ultimoEvento").asInt();
        jogar(beto, id, 2, "9-14");
        jogar(ana, id, 3, "22-18");
        Cliente betoDeNovo = Cliente.deNovo(arena.url(), beto);
        relogio.avancar(Duration.ofSeconds(90));               // a internet dele caiu na própria vez
        JsonNode eventos = betoDeNovo.get("/api/v1/partidas/" + id + "/eventos?depois=" + visto).json();
        assertEquals(2, eventos.size(), eventos::toString);
        assertEquals("22-18", eventos.get(1).get("lance").get("lance").get("texto").asString());
        JsonNode p = ver(betoDeNovo, id);
        assertEquals(1, p.get("meuAssento").asInt());
        assertEquals(1, p.get("estado").get("vez").asInt());
        confereRelogio(p, 300_000, 210_000);
    }

    @Test
    void mandarDeNovoOLanceQueJaEntrouNaoGastaNada() {
        String id = comRelogio(ana, beto, 5, 3);
        relogio.avancar(Duration.ofSeconds(10));
        jogar(ana, id, 1, "23-19");                            // entrou, mas a resposta se perdeu no caminho
        Resposta r = Partidas.damas(ana, id, 1, "23-19");
        assertEquals(409, r.status());
        assertEquals("/erros/numero-ocupado", r.texto("type"));
        confereRelogio(ver(ana, id), 293_000, 300_000);
    }

    @Test
    @Timeout(60)
    void aArenaReiniciaEORelogioContinuaCerto() {
        String banco = "spring.datasource.url=jdbc:h2:mem:r" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        Class<?>[] extras = {RelogioDeTeste.Config.class};
        Cliente carla;
        String correndo;
        String acabou;
        String desistiu;
        RelogioDeTeste antes;
        try (Servidores.Ligado uma = Servidores.spring(extras, banco)) {
            antes = uma.bean(RelogioDeTeste.class);
            carla = Cliente.jogador(uma.url(), "carla");
            Cliente dani = Cliente.jogador(uma.url(), "dani");
            correndo = comRelogio(carla, dani, 5, 2);
            acabou = comRelogio(carla, dani, 1, 0);
            desistiu = comRelogio(carla, dani, 5, 0);
            antes.avancar(Duration.ofSeconds(30));
            jogar(carla, correndo, 1, "23-19");
            dani.post("/api/v1/partidas/" + desistiu + "/abandono", "{}");
            antes.avancar(Duration.ofSeconds(40));
            confereFimPorTempo(ver(carla, acabou), 1);
        }
        try (Servidores.Ligado outra = Servidores.spring(extras, banco)) {
            RelogioDeTeste agora = outra.bean(RelogioDeTeste.class);
            agora.avancar(Duration.between(agora.instant(), antes.instant()));      // a mesma hora de quando desligou
            Cliente deNovo = Cliente.deNovo(outra.url(), carla);
            confereRelogio(ver(deNovo, correndo), 272_000, 260_000);
            confereFimPorTempo(ver(deNovo, acabou), 1);
            assertEquals("abandono", ver(deNovo, desistiu).get("situacao").get("motivo").asString());
            agora.avancar(Duration.ofSeconds(261));
            confereFimPorTempo(ver(deNovo, correndo), 0);
        }
    }

    // ------------------------------------------------------------------ a fila

    @Test
    void aFilaSoJuntaQuemQuerOMesmoRitmo() throws Exception {
        Cliente carla = Cliente.jogador(arena.url(), "carla");
        entrarNaFila(ana, "{\"minutos\":3}");
        entrarNaFila(carla, "{\"minutos\":10}");
        entrarNaFila(beto, "{\"minutos\":3,\"incrementoSegundos\":0}");          // sem dizer, o incremento é zero
        String deAna = partidaDaFila(ana);
        assertEquals(deAna, partidaDaFila(beto));
        confereRelogio(ver(ana, deAna), 180_000, 180_000);
        assertEquals(0, carla.get("/api/v1/fila/eventos?depois=0").json().size());
        carla.delete("/api/v1/fila");
    }

    // ------------------------------------------------------------------ apoio

    static String comRelogio(Cliente brancas, Cliente pretas, int minutos, int incremento) {
        return Partidas.abrir(brancas, "{\"jogo\":\"damas\",\"adversarios\":[\"" + pretas.apelido()
                + "\"],\"ritmo\":{\"minutos\":" + minutos + ",\"incrementoSegundos\":" + incremento + "}}");
    }

    static JsonNode ver(Cliente c, String id) {
        return c.get("/api/v1/partidas/" + id).json();
    }

    static void confereRelogio(JsonNode comRelogio, long brancas, long pretas) {
        JsonNode r = comRelogio.get("relogio");
        assertTrue(r != null && r.has("0") && r.has("1"), () -> "faltou o relogio: " + comRelogio);
        assertEquals(brancas, r.get("0").asLong(), 5, "brancas (assento 0)");
        assertEquals(pretas, r.get("1").asLong(), 5, "pretas (assento 1)");
    }

    /** Quem ficou sem tempo perde, e o outro vence. */
    static void confereFimPorTempo(JsonNode p, int vencedor) {
        JsonNode s = p.get("situacao");
        assertTrue(s.get("terminou").asBoolean(), "o tempo acabou, e a partida seguiu");
        assertEquals("tempo", s.get("motivo").asString());
        assertEquals(1, s.get("vencedores").size());
        assertEquals(vencedor, s.get("vencedores").get(0).asInt(), "quem ficou sem tempo perde");
    }

    static void entrarNaFila(Cliente c, String ritmo) {
        assertEquals(202, c.post("/api/v1/fila", "{\"jogo\":\"damas\",\"ritmo\":" + ritmo + "}").status());
    }

    static String partidaDaFila(Cliente c) {
        for (int vez = 0; vez < 5; vez++) {
            JsonNode e = c.get("/api/v1/fila/eventos?depois=0").json();
            if (!e.isEmpty()) return e.get(0).get("partida").asString();
        }
        throw new AssertionError("a fila não formou a partida");
    }
}
