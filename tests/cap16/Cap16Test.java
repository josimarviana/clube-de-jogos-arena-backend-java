package cap16;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.ArenaCompartilhada;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** Cap. 16, projeto do curso I: uma partida inteira de damas entre duas contas, só pela API. */
class Cap16Test {

    static final ArenaCompartilhada ARENA = new ArenaCompartilhada();

    @AfterAll
    static void desligar() {
        ARENA.desligarDeVez();
    }

    @Test
    void umaPartidaInteiraDeDamasEntreDuasContas() {
        Cliente ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        Cliente beto = Cliente.jogador(ARENA.ligado().url(), "beto");
        String id = Partidas.damas(ana, beto);
        Cliente[] vez = {ana, beto};
        int numero = 0;
        JsonNode partida = ana.get("/api/v1/partidas/" + id).json();
        while (!partida.get("situacao").get("terminou").asBoolean()) {
            assertTrue(numero < 400, "a partida não acabou em 400 lances");
            Cliente quem = vez[partida.get("estado").get("vez").asInt()];
            JsonNode legais = quem.get("/api/v1/partidas/" + id + "/lances-legais").json();
            JsonNode escolhido = legais.get(numero % legais.size());
            Resposta r = quem.post("/api/v1/partidas/" + id + "/lances", "{\"numero\":" + (numero + 1) + ",\"lance\":" + escolhido + "}");
            assertEquals(201, r.status(), r::toString);
            numero++;
            partida = ana.get("/api/v1/partidas/" + id).json();
        }
        assertEquals(numero, partida.get("numero").asInt());
        assertEquals("regras", partida.get("situacao").get("motivo").asString());
        assertEquals(numero, ana.get("/api/v1/partidas/" + id + "/lances").json().size());
        JsonNode eventos = beto.get("/api/v1/partidas/" + id + "/eventos?depois=" + numero).json();
        assertEquals("fim", eventos.get(eventos.size() - 1).get("tipo").asString(), "o último evento é o fim");
    }

    @Test
    void aPartidaAcabadaApareceNaListaDosDois() {
        Cliente ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        Cliente beto = Cliente.jogador(ARENA.ligado().url(), "beto");
        String id = Partidas.damas(ana, beto);
        assertEquals(200, beto.post("/api/v1/partidas/" + id + "/abandono", null).status());
        for (Cliente c : new Cliente[] {ana, beto}) {
            JsonNode lista = c.get("/api/v1/partidas?jogador=" + c.apelido() + "&emAndamento=false").json();
            assertEquals(1, lista.size());
            assertEquals(id, lista.get(0).get("id").asString());
        }
    }
}
