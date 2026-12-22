package cap11;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import tools.jackson.databind.JsonNode;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Cap. 11: JPA e Repository. GET /partidas lista em páginas de 20, da mais nova para a mais antiga,
 * com os filtros jogo, jogador e emAndamento, e sai em poucas consultas, não em uma por partida.
 */
class Cap11Test {

    static Servidores.Ligado arena;
    static Cliente ana;
    static Cliente beto;
    static final List<String> daAna = new ArrayList<>();   // as 25 partidas da ana, na ordem em que foram abertas

    @BeforeAll
    static void partidas() {
        arena = Servidores.spring("spring.jpa.properties.hibernate.generate_statistics=true");
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        for (int i = 0; i < 25; i++) daAna.add(Partidas.damas(ana, beto));
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static List<String> ids(JsonNode lista) {
        List<String> ids = new ArrayList<>();
        for (JsonNode p : lista) ids.add(p.get("id").asString());
        return ids;
    }

    @Test
    void aListaDeVinteSaiEmAteDuasConsultas() {
        Statistics st = arena.bean(EntityManagerFactory.class).unwrap(SessionFactory.class).getStatistics();
        st.setStatisticsEnabled(true);
        st.clear();
        var r = ana.get("/api/v1/partidas?jogo=damas");
        assertEquals(200, r.status(), r::toString);
        assertEquals(20, r.json().size(), "a página tem 20 partidas");
        assertEquals(2, r.json().get(0).get("assentos").size());
        long consultas = st.getPrepareStatementCount();
        assertTrue(consultas <= 2, "a lista fez " + consultas + " consultas: é o problema das N+1 consultas");
    }

    @Test
    void aMaisNovaVemPrimeiro() {
        List<String> primeira = ids(ana.get("/api/v1/partidas?jogador=" + ana.apelido()).json());
        List<String> segunda = ids(ana.get("/api/v1/partidas?jogador=" + ana.apelido() + "&pagina=1").json());
        assertEquals(daAna.get(24), primeira.get(0), "a primeira da página 0 é a última aberta");
        assertEquals(daAna.get(0), segunda.get(segunda.size() - 1), "a última da página 1 é a primeira aberta");
    }

    @Test
    void aSegundaPaginaTemORestante() {
        assertEquals(5, ana.get("/api/v1/partidas?jogo=damas&jogador=" + ana.apelido() + "&pagina=1").json().size());
    }

    @Test
    void umaPaginaAlemDoFimVemVazia() {
        var r = ana.get("/api/v1/partidas?jogo=damas&pagina=99");
        assertEquals(200, r.status());
        assertEquals(0, r.json().size());
    }

    @Test
    void oFiltroPorJogadorAchaSoAsDele() {
        Cliente caio = Cliente.jogador(arena.url(), "caio");
        Partidas.contraComputador(caio);
        assertEquals(1, ana.get("/api/v1/partidas?jogador=" + caio.apelido()).json().size());
        assertEquals(0, ana.get("/api/v1/partidas?jogo=xadrez").json().size());
    }

    @Test
    void oFiltroPorJogadorNaoCortaOsOutrosAssentos() {
        var lista = ana.get("/api/v1/partidas?jogador=" + beto.apelido()).json();
        assertEquals(20, lista.size());
        for (JsonNode p : lista)
            assertEquals(2, p.get("assentos").size(), "a partida tem os dois assentos, não só o do jogador do filtro: " + p);
    }

    @Test
    void oFiltroEmAndamentoSeparaAsQueTerminaram() {
        Cliente dani = Cliente.jogador(arena.url(), "dani");
        Cliente eva = Cliente.jogador(arena.url(), "eva");
        String abandonada = Partidas.damas(dani, eva);
        String correndo = Partidas.damas(dani, eva);
        assertEquals(200, eva.post("/api/v1/partidas/" + abandonada + "/abandono", null).status());
        String deDani = "/api/v1/partidas?jogador=" + dani.apelido();
        assertEquals(List.of(correndo), ids(ana.get(deDani + "&emAndamento=true").json()));
        assertEquals(List.of(abandonada), ids(ana.get(deDani + "&emAndamento=false").json()));
        assertEquals(List.of(correndo, abandonada), ids(ana.get(deDani).json()));
    }

    @Test
    void aPaginaNegativaEhPedidoInvalido() {
        Partidas.confereProblema(ana.get("/api/v1/partidas?pagina=-1"), 400);
    }
}
