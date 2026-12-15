package cap19;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Cap. 19: papéis. Jogador joga; árbitro também anula partidas; admin também cria torneios.
 * Quem é árbitro vem da configuração arena.arbitros (lista de apelidos); o papel vai dentro do token.
 */
class Cap19Test {

    static Servidores.Ligado arena;
    static String nomeDoArbitro = "rita_" + Long.toString(System.nanoTime() % 1_000_000, 36);

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring("arena.arbitros=" + nomeDoArbitro);
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    @Test
    void jogadorNaoAnulaPartida() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        assertEquals(403, ana.post("/api/v1/partidas/" + id + "/anulacao", null).status());
    }

    @Test
    void arbitroAnulaPartida() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente rita = Cliente.jogadorComApelidoExato(arena.url(), nomeDoArbitro);
        String id = Partidas.contraComputador(ana);
        var r = rita.post("/api/v1/partidas/" + id + "/anulacao", null);
        assertEquals(200, r.status(), r::toString);
        var situacao = ana.get("/api/v1/partidas/" + id).json().get("situacao");
        assertTrue(situacao.get("terminou").asBoolean());
        assertEquals("anulada", situacao.get("motivo").asString());
        assertEquals(409, Partidas.damas(ana, id, 1, "23-19").status(), "partida anulada não aceita lance");
    }

    @Test
    void semTokenNinguemAnula() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        assertEquals(401, Cliente.anonimo(arena.url()).post("/api/v1/partidas/" + id + "/anulacao", null).status());
    }
}
