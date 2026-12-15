package cap15;

import static apoio.Partidas.ABERTURA_COM_CAPTURA_DUPLA;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Cap. 15: Testcontainers com PostgreSQL de verdade. O H2 aceita coisas que o PostgreSQL recusa
 * (tipos, nomes, ordem sem ORDER BY); aqui a Arena roda no banco da produção.
 * Sem Docker na máquina, estes testes são pulados; na CI do GitHub eles rodam.
 */
@Testcontainers(disabledWithoutDocker = true)
class Cap15Test {

    static PostgreSQLContainer banco;

    @BeforeAll
    static void ligarBanco() {
        banco = new PostgreSQLContainer("postgres:17-alpine");
        banco.start();
    }

    @AfterAll
    static void desligarBanco() {
        banco.stop();
    }

    Servidores.Ligado arena() {
        return Servidores.spring("spring.datasource.url=" + banco.getJdbcUrl(),
                "spring.datasource.username=" + banco.getUsername(),
                "spring.datasource.password=" + banco.getPassword());
    }

    @Test
    void aPartidaInteiraNoPostgresql() {
        String id;
        Cliente ana;
        Cliente beto;
        try (var arena = arena()) {
            ana = Cliente.jogador(arena.url(), "ana");
            beto = Cliente.jogador(arena.url(), "beto");
            id = Partidas.damas(ana, beto);
            Cliente[] quem = {ana, beto, ana, beto};
            for (int i = 0; i < 4; i++) jogar(quem[i], id, i + 1, ABERTURA_COM_CAPTURA_DUPLA[i]);
        }
        try (var arena = arena()) {
            Cliente ana2 = Cliente.deNovo(arena.url(), ana);
            var lances = ana2.get("/api/v1/partidas/" + id + "/lances").json();
            assertEquals(4, lances.size());
            for (int i = 0; i < 4; i++) assertEquals(ABERTURA_COM_CAPTURA_DUPLA[i], lances.get(i).get("lance").get("texto").asString());
            jogar(ana2, id, 5, "26-23");
        }
    }

    @Test
    void aListaTemOrdemCertaNoPostgresql() {
        try (var arena = arena()) {
            Cliente ana = Cliente.jogador(arena.url(), "ana");
            String primeira = Partidas.contraComputador(ana);
            String segunda = Partidas.contraComputador(ana);
            var lista = ana.get("/api/v1/partidas?jogador=" + ana.apelido()).json();
            assertEquals(2, lista.size());
            assertEquals(segunda, lista.get(0).get("id").asString(), "a mais nova vem primeiro");
            assertEquals(primeira, lista.get(1).get("id").asString());
        }
    }
}
