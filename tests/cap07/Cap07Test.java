package cap07;

import static org.junit.jupiter.api.Assertions.assertEquals;

import apoio.ArenaCompartilhada;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cap. 7: Bean Validation. O que tem forma errada nem chega ao juiz: volta 400. */
class Cap07Test {

    static final ArenaCompartilhada ARENA = new ArenaCompartilhada();

    Cliente ana;
    Cliente beto;

    @AfterAll
    static void desligar() {
        ARENA.desligarDeVez();
    }

    @BeforeEach
    void contas() {
        ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        beto = Cliente.jogador(ARENA.ligado().url(), "beto");
    }

    Resposta enviar(String id, String corpo) {
        return ana.post("/api/v1/partidas/" + id + "/lances", corpo);
    }

    @Test
    void noventaENoveParaZeroERecusado() {
        String id = Partidas.damas(ana, beto);
        assertEquals(400, Partidas.damas(ana, id, 1, "99-0").status());
    }

    @Test
    void paradaForaDoTabuleiroERecusada() {
        String id = Partidas.damas(ana, beto);
        assertEquals(400, enviar(id, "{\"numero\":1,\"lance\":{\"jogo\":\"damas\",\"de\":23,\"para\":16,\"paradas\":[40]}}").status());
    }

    /** A forma é conferida antes de olhar de que jogo é a partida: o lance de xadrez torto volta 400 até numa partida de damas. */
    @Test
    void promocaoInvalidaERecusada() {
        String id = Partidas.damas(ana, beto);
        assertEquals(400, enviar(id, "{\"numero\":1,\"lance\":{\"jogo\":\"xadrez\",\"de\":\"e2\",\"para\":\"e4\",\"promocao\":\"R\"}}").status());
        assertEquals(400, enviar(id, "{\"numero\":1,\"lance\":{\"jogo\":\"xadrez\",\"de\":\"e9\",\"para\":\"e4\"}}").status());
    }

    @Test
    void tipoVazioNoBaralhoERecusado() {
        String id = Partidas.damas(ana, beto);
        assertEquals(400, enviar(id, "{\"numero\":1,\"lance\":{\"jogo\":\"baralho\",\"tipo\":\"\"}}").status());
    }

    @Test
    void numeroDoLanceComecaEmUm() {
        String id = Partidas.damas(ana, beto);
        assertEquals(400, enviar(id, "{\"numero\":0,\"lance\":" + Partidas.lanceDeDamas("23-19") + "}").status());
        assertEquals(400, enviar(id, "{\"lance\":" + Partidas.lanceDeDamas("23-19") + "}").status());
    }

    @Test
    void jogoDesconhecidoERecusado() {
        String id = Partidas.damas(ana, beto);
        assertEquals(400, enviar(id, "{\"numero\":1,\"lance\":{\"jogo\":\"domino\",\"de\":1,\"para\":2}}").status());
    }

    /**
     * O lance de outro jogo também é erro de quem mandou (400): nenhuma jogada de xadrez cabe numa partida de damas.
     * Já o lance de damas bem formado que o juiz não aceita é 422: o cliente está certo, a jogada é que não vale.
     */
    @Test
    void lanceDeOutroJogoE400EOIlegalE422() {
        String id = Partidas.damas(ana, beto);
        assertEquals(400, enviar(id, "{\"numero\":1,\"lance\":{\"jogo\":\"xadrez\",\"de\":\"e2\",\"para\":\"e4\"}}").status());
        assertEquals(422, Partidas.damas(ana, id, 1, "21-18").status());
    }

    @Test
    void semCasaDeSaidaERecusado() {
        String id = Partidas.damas(ana, beto);
        assertEquals(400, enviar(id, "{\"numero\":1,\"lance\":{\"jogo\":\"damas\",\"para\":19}}").status());
    }

    @Test
    void oLanceBemFormadoPassa() {
        String id = Partidas.damas(ana, beto);
        assertEquals(201, Partidas.damas(ana, id, 1, "23-19").status());
    }
}
