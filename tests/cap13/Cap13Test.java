package cap13;

import static apoio.Partidas.ABERTURA_COM_CAPTURA_DUPLA;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.ComPlacarDeTeste;
import apoio.Partidas;
import apoio.Servidores;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Cap. 13: o lance e o placar (aluno.partidas.Placar) entram na mesma transação.
 * Se o placar falha no meio, o lance também não fica: nem no banco, nem na partida em memória.
 */
class Cap13Test {

    static Servidores.Ligado arena;
    Cliente ana;
    Cliente beto;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring(new Class<?>[] {ComPlacarDeTeste.class});
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    @AfterEach
    void consertar() {
        ComPlacarDeTeste.PLACAR.falhar = false;
    }

    @Test
    void falhaNoPlacarDesfazOLance() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        ComPlacarDeTeste.PLACAR.falhar = true;
        var r = Partidas.damas(ana, id, 1, "23-19");
        assertTrue(r.status() >= 500, "o placar falhou, o lance não pode dar certo: " + r);
        assertEquals(0, ana.get("/api/v1/partidas/" + id + "/lances").json().size(), "o lance ficou sem placar");
        assertEquals(0, ana.get("/api/v1/partidas/" + id).json().get("numero").asInt());
        assertEquals(0, ana.get("/api/v1/partidas/" + id).json().get("estado").get("vez").asInt(), "a vez mudou mesmo assim");
        ComPlacarDeTeste.PLACAR.falhar = false;
        jogar(ana, id, 1, "23-19");
    }

    @Test
    void nenhumLanceSemPlacar() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        Cliente[] quem = {ana, beto, ana, beto};
        for (int i = 0; i < 4; i++) jogar(quem[i], id, i + 1, ABERTURA_COM_CAPTURA_DUPLA[i]);
        assertEquals(4, ComPlacarDeTeste.PLACAR.lances(UUID.fromString(id)));
        assertEquals(4, ana.get("/api/v1/partidas/" + id + "/lances").json().size());
    }
}
