package cap11;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Cap. 11: JPA e Repository. A lista de partidas sai em poucas consultas, não em uma por partida. */
class Cap11Test {

    static Servidores.Ligado arena;
    static Cliente ana;
    static Cliente beto;

    @BeforeAll
    static void partidas() {
        arena = Servidores.spring("spring.jpa.properties.hibernate.generate_statistics=true");
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        for (int i = 0; i < 25; i++) Partidas.damas(ana, beto);
    }

    @AfterAll
    static void desligar() {
        arena.close();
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
}
