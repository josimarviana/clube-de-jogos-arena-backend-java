package cap08;

import static apoio.Partidas.confereProblema;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.ArenaCompartilhada;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cap. 8: todo erro sai no mesmo formato (ProblemDetail), e o lance ilegal traz a lista dos legais. */
class Cap08Test {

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

    @Test
    void oLanceIlegalTrazOsLancesLegais() {
        String id = Partidas.damas(ana, beto);
        Resposta r = Partidas.damas(ana, id, 1, "21-18");
        confereProblema(r, 422);
        assertEquals("/erros/lance-ilegal", r.texto("type"));
        List<String> legais = new ArrayList<>();
        r.json().get("lancesLegais").forEach(l -> legais.add(l.get("texto").asString()));
        assertEquals(List.of("21-17", "22-17", "22-18", "23-18", "23-19", "24-19", "24-20"), legais.stream().sorted().toList());
    }

    @Test
    void depoisDoLanceIlegalNadaMuda() {
        String id = Partidas.damas(ana, beto);
        Partidas.damas(ana, id, 1, "21-18");
        assertEquals(0, ana.get("/api/v1/partidas/" + id).json().get("numero").asInt());
        jogar(ana, id, 1, "23-19");
    }

    @Test
    void partidaQueNaoExisteTemOMesmoFormato() {
        confereProblema(ana.get("/api/v1/partidas/" + UUID.randomUUID()), 404);
    }

    @Test
    void pedidoMalFormadoTemOMesmoFormato() {
        String id = Partidas.damas(ana, beto);
        Resposta r = ana.post("/api/v1/partidas/" + id + "/lances", "{\"numero\":1,\"lance\":");
        confereProblema(r, 400);
        Resposta r2 = Partidas.damas(ana, id, 1, "0-4");
        confereProblema(r2, 400);
        assertEquals("/erros/pedido-invalido", r2.texto("type"));
    }

    @Test
    void foraDaVezTemOMesmoFormato() {
        String id = Partidas.damas(ana, beto);
        Resposta r = Partidas.damas(beto, id, 1, "9-14");
        confereProblema(r, 409);
        assertEquals("/erros/fora-da-vez", r.texto("type"));
    }

    @Test
    void oErroNaoMostraAPilhaDoJava() {
        String id = Partidas.damas(ana, beto);
        Resposta r = ana.post("/api/v1/partidas/" + id + "/lances", "{\"numero\":\"um\",\"lance\":{}}");
        confereProblema(r, 400);
        assertTrue(!r.corpo().contains("Exception") && !r.corpo().contains("at aluno.") && !r.corpo().contains("java."), r::toString);
    }

    @Test
    void osErrosDoSpringTambemTemOMesmoFormato() {
        String id = Partidas.damas(ana, beto);
        confereProblema(ana.get("/api/v1/partidas/" + id + "/eventos"), 400);
        confereProblema(ana.delete("/api/v1/partidas/" + id + "/lances"), 405);
        confereProblema(ana.get("/api/v1/partida-que-nao-existe"), 404);
    }
}
