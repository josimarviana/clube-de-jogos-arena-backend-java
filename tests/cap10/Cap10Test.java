package cap10;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import aluno.ranking.RankingDoMes;
import aluno.ranking.Vencedor;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Cap. 10: o ranking do mês, em SQL. Quem abandona perde (POST /partidas/{id}/abandono).
 * O mês é o de Brasília (America/Sao_Paulo), contado pelo fim da partida.
 */
class Cap10Test {

    static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");
    static Servidores.Ligado arena;
    static Cliente ana;
    static Cliente beto;
    static Cliente caio;

    @BeforeAll
    static void partidas() {
        arena = Servidores.spring();
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        caio = Cliente.jogador(arena.url(), "caio");
        abandona(beto, Partidas.damas(ana, beto));   // ana vence
        abandona(beto, Partidas.damas(ana, beto));   // ana vence
        abandona(ana, Partidas.damas(beto, ana));    // beto vence
        abandona(beto, Partidas.damas(caio, beto));  // caio vence
        abandona(ana, Partidas.damas(caio, ana));    // caio vence
        abandona(ana, Partidas.xadrez(beto, ana));   // beto vence, mas no xadrez
        Partidas.damas(beto, caio);                  // em andamento: não conta
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static void abandona(Cliente quem, String id) {
        var r = quem.post("/api/v1/partidas/" + id + "/abandono", null);
        assertEquals(200, r.status(), r::toString);
    }

    RankingDoMes ranking() {
        return arena.bean(RankingDoMes.class);
    }

    @Test
    void quemMaisGanhouVemPrimeiro() {
        List<Vencedor> v = ranking().vencedores("damas", YearMonth.now(BRASILIA));
        assertEquals(3, v.size(), v::toString);
        assertEquals(2, v.get(0).vitorias());
        assertTrue(v.get(0).apelido().equals(ana.apelido()) || v.get(0).apelido().equals(caio.apelido()));
    }

    @Test
    void noEmpateDaContagemValeAOrdemDoApelido() {
        List<Vencedor> v = ranking().vencedores("damas", YearMonth.now(BRASILIA));
        assertEquals(List.of(new Vencedor(ana.apelido(), 2), new Vencedor(caio.apelido(), 2), new Vencedor(beto.apelido(), 1)), v);
    }

    @Test
    void cadaJogoTemOSeuRanking() {
        assertEquals(List.of(new Vencedor(beto.apelido(), 1)), ranking().vencedores("xadrez", YearMonth.now(BRASILIA)));
    }

    @Test
    void umMesSemPartidasDaListaVazia() {
        assertEquals(List.of(), ranking().vencedores("damas", YearMonth.now(BRASILIA).minusMonths(3)));
        assertEquals(List.of(), ranking().vencedores("baralho", YearMonth.now(BRASILIA)));
    }
}
