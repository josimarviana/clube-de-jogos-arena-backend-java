package cap15;

import static apoio.Partidas.ABERTURA_COM_CAPTURA_DUPLA;
import static apoio.Partidas.confereProblema;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import aluno.ranking.RankingDoMes;
import aluno.ranking.Vencedor;
import apoio.Banco;
import apoio.Cliente;
import apoio.ComPlacarDeTeste;
import apoio.Partidas;
import apoio.Servidores;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Cap. 15: a Arena no banco da produção, um PostgreSQL de verdade que nasce num contêiner e some no fim.
 * O H2 aceita consultas que o PostgreSQL recusa e ordena os nulos de outro jeito; aqui a diferença aparece.
 * Sem Docker na máquina, estes testes são pulados; na CI do GitHub eles rodam.
 */
@Tag("banco")
@Testcontainers(disabledWithoutDocker = true)
class Cap15Test {

    static PostgreSQLContainer banco;
    static Servidores.Ligado arena;   // uma Arena para a classe; cada teste cria os seus jogadores

    @BeforeAll
    static void ligar() {
        banco = new PostgreSQLContainer("postgres:17-alpine");
        banco.start();
        arena = ligarArena(banco.getDatabaseName());
    }

    @AfterAll
    static void desligar() {
        if (arena != null) arena.close();
        if (banco != null) banco.stop();
    }

    @AfterEach
    void consertar() {
        ComPlacarDeTeste.PLACAR.falhar = false;
    }

    static String url(String base) {
        return "jdbc:postgresql://" + banco.getHost() + ":" + banco.getMappedPort(5432) + "/" + base;
    }

    static Servidores.Ligado ligarArena(String base, Class<?>... extras) {
        return Servidores.spring(extras, "spring.datasource.url=" + url(base),
                "spring.datasource.username=" + banco.getUsername(),
                "spring.datasource.password=" + banco.getPassword());
    }

    static Connection conectar(String base) throws SQLException {
        return DriverManager.getConnection(url(base), banco.getUsername(), banco.getPassword());
    }

    // ---- normais

    @Test
    void aArenaDosTestesEstaMesmoNoPostgresql() throws SQLException {
        try (Connection c = arena.bean(DataSource.class).getConnection()) {
            assertEquals("PostgreSQL", c.getMetaData().getDatabaseProductName(),
                    "a Arena ligou em outro banco: a URL não pode estar fixa no código");
            assertTrue(Banco.contar(c, "flyway_schema_history") >= 1, "nenhuma migração rodou no PostgreSQL");
        }
    }

    @Test
    void aPartidaInteiraNoPostgresql() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        Cliente[] quem = {ana, beto, ana, beto};
        for (int i = 0; i < 4; i++) jogar(quem[i], id, i + 1, ABERTURA_COM_CAPTURA_DUPLA[i]);
        try (var outra = ligarArena(banco.getDatabaseName())) {   // outra Arena no mesmo banco: refaz do que foi gravado
            Cliente ana2 = Cliente.deNovo(outra.url(), ana);
            var lances = ana2.get("/api/v1/partidas/" + id + "/lances").json();
            assertEquals(4, lances.size());
            for (int i = 0; i < 4; i++) assertEquals(ABERTURA_COM_CAPTURA_DUPLA[i], lances.get(i).get("lance").get("texto").asString());
            jogar(ana2, id, 5, "26-23");
        }
    }

    @Test
    void aListaTemOrdemCertaNoPostgresql() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String primeira = Partidas.contraComputador(ana);
        String segunda = Partidas.contraComputador(ana);
        assertEquals(List.of(segunda, primeira), ids(ana, "?jogador=" + ana.apelido()), "a mais nova vem primeiro");
    }

    @Test
    void oRankingDoMesNoPostgresql() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        abandona(beto, Partidas.xadrez(ana, beto));
        abandona(beto, Partidas.xadrez(ana, beto));
        abandona(ana, Partidas.xadrez(ana, beto));
        Partidas.xadrez(ana, beto);   // em andamento: não conta
        List<Vencedor> v = arena.bean(RankingDoMes.class)
                .vencedores("xadrez", YearMonth.now(ZoneId.of("America/Sao_Paulo"))).stream()
                .filter(x -> x.apelido().equals(ana.apelido()) || x.apelido().equals(beto.apelido())).toList();
        assertEquals(List.of(new Vencedor(ana.apelido(), 2), new Vencedor(beto.apelido(), 1)), v);
    }

    // ---- limites

    @Test
    void cadaFiltroDaListaFuncionaSozinhoEJunto() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String terminada = Partidas.damas(ana, beto);
        abandona(beto, terminada);
        String corre = Partidas.xadrez(ana, beto);
        String dela = "jogador=" + ana.apelido();
        assertEquals(List.of(corre, terminada), ids(ana, "?" + dela));
        assertEquals(List.of(corre), ids(ana, "?emAndamento=true&" + dela));
        assertEquals(List.of(terminada), ids(ana, "?emAndamento=false&" + dela));
        assertEquals(List.of(terminada), ids(ana, "?jogo=damas&" + dela));
        assertEquals(List.of(), ids(ana, "?jogo=damas&emAndamento=true&" + dela));
        assertTrue(ids(ana, "").contains(corre), "sem filtro nenhum, a partida mais nova está na primeira página");
    }

    @Test
    void asPartidasAntigasPassamPelasMigracoesNoPostgresql() throws SQLException {
        try (Connection c = conectar(banco.getDatabaseName()); var s = c.createStatement()) {
            s.execute("create database antes");
            s.execute("create database depois");
        }
        Cliente ana;
        Cliente beto;
        String id;
        try (var a = ligarArena("antes")) {
            ana = Cliente.jogador(a.url(), "ana");
            beto = Cliente.jogador(a.url(), "beto");
            id = Partidas.damas(ana, beto);
            jogar(ana, id, 1, "23-19");
            jogar(beto, id, 2, "9-14");
        }
        var tudo = Flyway.configure().dataSource(url("depois"), banco.getUsername(), banco.getPassword());
        var versoes = tudo.load().info().pending();
        int doBaralho = -1;
        for (int i = 0; i < versoes.length; i++)
            if (versoes[i].getDescription().toLowerCase(Locale.ROOT).contains("baralho")) doBaralho = i;
        assertTrue(doBaralho > 0, "falta a migração do baralho (cap. 12)");
        Flyway.configure().dataSource(url("depois"), banco.getUsername(), banco.getPassword())
                .target(versoes[doBaralho - 1].getVersion()).load().migrate();
        try (Connection de = conectar("antes"); Connection para = conectar("depois")) {
            Banco.copiar(de, para);
        }
        try (var b = ligarArena("depois")) {   // a Arena sobe e aplica o resto, com a partida lá dentro
            Cliente ana2 = Cliente.deNovo(b.url(), ana);
            assertEquals(2, ana2.get("/api/v1/partidas/" + id).json().get("numero").asInt());
            jogar(ana2, id, 3, "22-18");
        }
    }

    // ---- inválidos

    @Test
    void oLanceRepetidoERecusadoEAPartidaContinua() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        jogar(ana, id, 1, "23-19");
        confereProblema(Partidas.damas(ana, id, 1, "23-19"), 409);
        jogar(beto, id, 2, "9-14");
        assertEquals(2, ana.get("/api/v1/partidas/" + id + "/lances").json().size());
    }

    @Test
    void aFalhaDoPlacarDesfazOLanceNoPostgresql() {
        Cliente ana;
        String id;
        try (var outra = ligarArena(banco.getDatabaseName(), ComPlacarDeTeste.class)) {
            ana = Cliente.jogador(outra.url(), "ana");
            id = Partidas.damas(ana, Cliente.jogador(outra.url(), "beto"));
            ComPlacarDeTeste.PLACAR.falhar = true;
            var r = Partidas.damas(ana, id, 1, "23-19");
            assertTrue(r.status() >= 500, "o placar falhou, o lance não pode dar certo: " + r);
        }
        // a outra Arena nunca viu esta partida: o que ela conta é o que ficou no banco
        assertEquals(0, Cliente.deNovo(arena.url(), ana).get("/api/v1/partidas/" + id + "/lances").json().size(),
                "o PostgreSQL ficou com o lance que o placar recusou");
    }

    // ---- apoio

    static void abandona(Cliente quem, String id) {
        var r = quem.post("/api/v1/partidas/" + id + "/abandono", null);
        assertEquals(200, r.status(), r::toString);
    }

    static List<String> ids(Cliente quem, String filtros) {
        var r = quem.get("/api/v1/partidas" + filtros);
        assertEquals(200, r.status(), r::toString);
        List<String> ids = new ArrayList<>();
        for (var p : r.json()) ids.add(p.get("id").asString());
        return ids;
    }
}
