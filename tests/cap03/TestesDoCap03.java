package cap03;

import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidor;
import apoio.Servidores;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cap. 3: rotas, métodos e códigos de status, ainda sem framework; e a espera longa dos adaptadores. */
public abstract class TestesDoCap03 {

    protected abstract Servidor ligar();

    protected Servidor servidor;
    protected Cliente ana;
    protected Cliente beto;

    @BeforeEach
    void ligarArena() {
        servidor = ligar();
        ana = Cliente.jogador(servidor.url(), "ana");
        beto = Cliente.jogador(servidor.url(), "beto");
    }

    @AfterEach
    void desligarArena() {
        servidor.close();
    }

    @Test
    void abrirPartidaResponde201ComId() {
        Resposta r = ana.post("/api/v1/partidas", "{\"jogo\":\"damas\",\"adversarios\":[\"" + beto.apelido() + "\"]}");
        assertEquals(201, r.status(), r::toString);
        Resposta outra = ana.post("/api/v1/partidas", "{\"jogo\":\"damas\",\"adversarios\":[\"" + beto.apelido() + "\"]}");
        assertNotEquals(r.texto("id"), outra.texto("id"), "cada partida tem o seu id");
    }

    @Test
    void partidaQueNaoExisteDa404() {
        assertEquals(404, ana.get("/api/v1/partidas/" + UUID.randomUUID()).status());
    }

    @Test
    void caminhoQueNaoExisteDa404() {
        assertEquals(404, ana.get("/api/v1/salas").status());
    }

    @Test
    void metodoErradoDa405() {
        String id = Partidas.damas(ana, beto);
        assertEquals(405, ana.delete("/api/v1/partidas/" + id + "/lances").status());
    }

    @Test
    void aEsperaLongaDevolveVazioNoTempo() {
        String id = Partidas.damas(ana, beto);
        long inicio = System.nanoTime();
        Resposta r = beto.get("/api/v1/partidas/" + id + "/eventos?depois=0");
        long ms = (System.nanoTime() - inicio) / 1_000_000;
        assertEquals(200, r.status(), r::toString);
        assertEquals(0, r.json().size(), "sem lance, a lista vem vazia");
        assertTrue(ms >= Servidores.ESPERA.toMillis() - 100, "esperou só " + ms + " ms");
        assertTrue(ms < Servidores.ESPERA.toMillis() + 5000, "esperou demais: " + ms + " ms");
    }

    @Test
    void aEsperaLongaEntregaOLanceDoAdversario() {
        String id = Partidas.damas(ana, beto);
        jogar(ana, id, 1, "23-19");
        Resposta r = beto.get("/api/v1/partidas/" + id + "/eventos?depois=0");
        assertEquals(1, r.json().size(), r::toString);
        assertEquals("23-19", r.json().get(0).get("lance").get("lance").get("texto").asString());
        assertEquals(1, r.json().get(0).get("numero").asInt(), "o primeiro evento é o de número 1");
    }
}
