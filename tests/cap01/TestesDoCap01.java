package cap01;

import static apoio.Partidas.damas;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Cap. 1: a Arena responde pela rede. Uma partida de damas em memória, um GET e um POST.
 * Estes mesmos testes rodam de novo no cap. 4, contra a Arena em Spring Boot.
 */
public abstract class TestesDoCap01 {

    protected abstract Servidor ligar();

    protected Servidor servidor;
    protected Cliente ana;
    protected Cliente beto;
    protected String id;

    @BeforeEach
    void ligarArena() {
        servidor = ligar();
        ana = Cliente.jogador(servidor.url(), "ana");
        beto = Cliente.jogador(servidor.url(), "beto");
        id = Partidas.damas(ana, beto);
    }

    @AfterEach
    void desligarArena() {
        servidor.close();
    }

    @Test
    void aPartidaRespondeComOTabuleiroDeDamas() {
        Resposta r = ana.get("/api/v1/partidas/" + id);
        assertEquals(200, r.status(), r::toString);
        assertEquals("damas", r.json().get("jogo").asString());
        assertEquals(0, r.json().get("estado").get("vez").asInt(), "as brancas começam (assento 0)");
    }

    @Test
    void umLanceValidoEAceito() {
        jogar(ana, id, 1, "23-19");
    }

    @Test
    void aCasaZeroNaoExiste() {
        assertEquals(400, damas(ana, id, 1, "0-4").status());
    }

    @Test
    void aCasa33NaoExiste() {
        assertEquals(400, damas(ana, id, 1, "24-33").status());
    }

    @Test
    void umCorpoVazioERecusado() {
        Resposta r = ana.post("/api/v1/partidas/" + id + "/lances", "");
        assertEquals(400, r.status(), r::toString);
    }

    @Test
    void depoisDoLanceAVezPassaParaAsPretas() {
        jogar(ana, id, 1, "23-19");
        Resposta r = ana.get("/api/v1/partidas/" + id);
        assertEquals(1, r.json().get("estado").get("vez").asInt());
        assertTrue(r.json().get("estado").get("tabuleiro").get(5).asString().length() == 8);
    }
}
