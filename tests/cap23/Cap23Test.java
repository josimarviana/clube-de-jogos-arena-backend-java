package cap23;

import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.RelogioDeTeste;
import apoio.Servidores;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 23: relógio e reconexão. A Arena pega a hora de um bean java.time.Clock (o teste põe um relógio que ele manda).
 * Com tempo esgotado, a partida acaba com motivo "tempo". Quem cai e volta recebe o estado e o que perdeu.
 */
class Cap23Test {

    static Servidores.Ligado arena;
    static RelogioDeTeste relogio;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring(new Class<?>[] {RelogioDeTeste.Config.class});
        relogio = arena.bean(RelogioDeTeste.class);
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static String comRelogio(Cliente brancas, Cliente pretas, int minutos, int incremento) {
        return Partidas.abrir(brancas, "{\"jogo\":\"damas\",\"adversarios\":[\"" + pretas.apelido()
                + "\"],\"ritmo\":{\"minutos\":" + minutos + ",\"incrementoSegundos\":" + incremento + "}}");
    }

    static JsonNode esperarFim(Cliente c, String id) throws InterruptedException {
        long limite = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        JsonNode p = c.get("/api/v1/partidas/" + id).json();
        while (!p.get("situacao").get("terminou").asBoolean() && System.nanoTime() < limite) {
            Thread.sleep(100);
            p = c.get("/api/v1/partidas/" + id).json();
        }
        return p;
    }

    @Test
    void tempoEsgotadoEncerraComMotivoTempo() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String id = comRelogio(ana, beto, 1, 0);
        jogar(ana, id, 1, "23-19");
        relogio.avancar(Duration.ofSeconds(61));
        JsonNode p = esperarFim(ana, id);
        assertTrue(p.get("situacao").get("terminou").asBoolean(), "o tempo das pretas acabou e a partida seguiu");
        assertEquals("tempo", p.get("situacao").get("motivo").asString());
        assertEquals(0, p.get("situacao").get("vencedores").get(0).asInt(), "quem ficou sem tempo perde");
    }

    @Test
    void oIncrementoEntraDepoisDoLance() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String id = comRelogio(ana, beto, 1, 5);
        relogio.avancar(Duration.ofSeconds(20));
        jogar(ana, id, 1, "23-19");
        JsonNode r = ana.get("/api/v1/partidas/" + id).json().get("relogio");
        assertEquals(45_000, r.get("0").asLong(), 1_000, "60 s - 20 s + 5 s");
        assertEquals(60_000, r.get("1").asLong(), 1_000);
    }

    @Test
    void quemReconectaRecebeOEstadoEOQuePerdeu() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String id = comRelogio(ana, beto, 5, 0);
        jogar(ana, id, 1, "23-19");
        int visto = beto.get("/api/v1/partidas/" + id).json().get("ultimoEvento").asInt();
        jogar(beto, id, 2, "9-14");
        jogar(ana, id, 3, "22-18");
        Cliente betoDeNovo = Cliente.deNovo(arena.url(), beto);
        JsonNode eventos = betoDeNovo.get("/api/v1/partidas/" + id + "/eventos?depois=" + visto).json();
        assertEquals(2, eventos.size(), eventos::toString);
        assertEquals("22-18", eventos.get(1).get("lance").get("lance").get("texto").asString());
        JsonNode p = betoDeNovo.get("/api/v1/partidas/" + id).json();
        assertEquals(1, p.get("meuAssento").asInt());
        assertEquals(1, p.get("estado").get("vez").asInt());
        assertTrue(p.get("relogio").has("1"));
    }

    @Test
    void semRitmoNaoHaRelogio() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        relogio.avancar(Duration.ofHours(3));
        JsonNode p = ana.get("/api/v1/partidas/" + id).json();
        assertTrue(!p.get("situacao").get("terminou").asBoolean());
        assertTrue(p.get("relogio") == null || p.get("relogio").isNull());
    }
}
