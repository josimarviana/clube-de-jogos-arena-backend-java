package cap02;

import static apoio.Partidas.ABERTURA_COM_CAPTURA_DUPLA;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidor;
import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cap. 2: o lance e a partida viajam em JSON, no formato do contrato (contracts/arena.schema.json). */
public abstract class TestesDoCap02 {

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
    void oLanceVoltaComOTextoDoLivro1() {
        JsonNode evento = jogar(ana, id, 1, "23-19").json();
        assertEquals("lance", evento.get("tipo").asString());
        JsonNode lance = evento.get("lance").get("lance");
        assertEquals("damas", lance.get("jogo").asString());
        assertEquals(23, lance.get("de").asInt());
        assertEquals(19, lance.get("para").asInt());
        assertEquals("23-19", lance.get("texto").asString());
        assertEquals(1, evento.get("lance").get("numero").asInt());
    }

    @Test
    void aCapturaDuplaLevaAsParadas() {
        Cliente[] quem = {ana, beto, ana, beto};
        JsonNode lance = null;
        for (int i = 0; i < ABERTURA_COM_CAPTURA_DUPLA.length; i++)
            lance = jogar(quem[i], id, i + 1, ABERTURA_COM_CAPTURA_DUPLA[i]).json().get("lance").get("lance");
        assertEquals(14, lance.get("de").asInt());
        assertEquals(16, lance.get("para").asInt());
        assertEquals(23, lance.get("paradas").get(0).asInt());
        assertTrue(lance.get("captura").asBoolean());
        assertEquals("14x23x16", lance.get("texto").asString());
    }

    @Test
    void umCampoComNomeErradoERecusado() {
        Resposta r = ana.post("/api/v1/partidas/" + id + "/lances",
                "{\"numero\":1,\"lance\":{\"jogo\":\"damas\",\"origem\":23,\"destino\":19}}");
        assertEquals(400, r.status(), r::toString);
    }

    @Test
    void oTabuleiroTemOitoLinhasDeOitoCasas() {
        JsonNode estado = ana.get("/api/v1/partidas/" + id).json().get("estado");
        assertEquals(8, estado.get("tabuleiro").size());
        for (JsonNode linha : estado.get("tabuleiro")) assertTrue(linha.asString().matches("[.bpBP]{8}"), linha::asString);
        assertEquals("b.b.b.b.", estado.get("tabuleiro").get(7).asString(), "a linha 7 é a das brancas");
    }
}
