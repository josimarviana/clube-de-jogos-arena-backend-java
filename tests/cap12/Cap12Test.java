package cap12;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Banco;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Cap. 12: migrações com o Flyway. O baralho pede uma coluna nova na partida, e ela chega numa migração nova,
 * cuja descrição tem a palavra "baralho" (por exemplo, V3__pontos_do_baralho.sql). Mil partidas gravadas antes
 * dela continuam lá depois, e a Arena continua jogando com elas.
 *
 * Como os testes fazem: gravam mil partidas numa Arena atual (banco A); montam um banco B só até a migração
 * anterior à do baralho; copiam para B as colunas que B já tem; rodam o resto das migrações em B e conferem.
 */
class Cap12Test {

    static final String H2 = ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";

    static Path pasta;
    static String urlA;
    static String urlB;
    static Cliente ana;
    static Cliente beto;
    static String contraOComputador;   // a primeira das mil, sem lance nenhum
    static String comDoisLances;       // ana × beto, com 23-19 e 9-14
    static String abandonada;          // ana × beto, o beto desistiu
    static MigrationInfo[] migracoes;
    static int doBaralho = -1;         // a posição da migração do baralho em migracoes
    static Set<String> colunasAntes;   // as colunas da partida em B antes da migração do baralho
    static List<String> tabelasAntes;  // as tabelas de B antes da migração do baralho
    static Servidores.Ligado depois;   // a Arena ligada no banco B, já migrado
    static final List<String> perdidas = new ArrayList<>();   // tabelas com menos linhas em B do que em A

    @BeforeAll
    static void milPartidasAntesDaMigracao() throws Exception {
        pasta = Files.createTempDirectory("cap12");
        urlA = "jdbc:h2:file:" + pasta.resolve("a") + H2;
        urlB = "jdbc:h2:file:" + pasta.resolve("b") + H2;
        try (var arena = Servidores.spring("spring.datasource.url=" + urlA)) {
            ana = Cliente.jogador(arena.url(), "ana");
            beto = Cliente.jogador(arena.url(), "beto");
            contraOComputador = Partidas.contraComputador(ana);
            for (int i = 1; i < 1000; i++) Partidas.contraComputador(ana);
            comDoisLances = Partidas.damas(ana, beto);
            Partidas.jogar(ana, comDoisLances, 1, "23-19");
            Partidas.jogar(beto, comDoisLances, 2, "9-14");
            abandonada = Partidas.damas(ana, beto);
            assertEquals(200, beto.post("/api/v1/partidas/" + abandonada + "/abandono", null).status());
        }

        migracoes = Flyway.configure().dataSource(urlA, "sa", "").load().info().applied();
        for (int i = 0; i < migracoes.length; i++)
            if (migracoes[i].getDescription().toLowerCase(Locale.ROOT).contains("baralho")) doBaralho = i;
        if (doBaralho < 1) return;   // o primeiro teste diz o que falta

        Flyway.configure().dataSource(urlB, "sa", "").target(migracoes[doBaralho - 1].getVersion()).load().migrate();
        try (Connection a = DriverManager.getConnection(urlA, "sa", ""); Connection b = DriverManager.getConnection(urlB, "sa", "")) {
            colunasAntes = Banco.colunas(b, "partida");
            tabelasAntes = Banco.tabelas(b);
            Banco.copiar(a, b);
        }
        Flyway.configure().dataSource(urlB, "sa", "").load().migrate();
        try (Connection a = DriverManager.getConnection(urlA, "sa", ""); Connection b = DriverManager.getConnection(urlB, "sa", "")) {
            for (String tabela : tabelasAntes)
                if (Banco.contar(a, tabela) != Banco.contar(b, tabela))
                    perdidas.add(tabela + " (" + Banco.contar(a, tabela) + " antes, " + Banco.contar(b, tabela) + " depois)");
        }
        depois = Servidores.spring("spring.datasource.url=" + urlB);
    }

    @AfterAll
    static void desligar() {
        if (depois != null) depois.close();
    }

    // ---- normais

    @Test
    void existeUmaMigracaoDoBaralhoDepoisDaPrimeira() {
        assertTrue(doBaralho > 0,
                "falta uma migração com \"baralho\" na descrição, depois da primeira (ex.: V3__pontos_do_baralho.sql)");
    }

    @Test
    void asMilPartidasEOsLancesContinuamLa() throws SQLException {
        assertTrue(doBaralho > 0, "falta a migração do baralho");
        assertEquals(List.of(), perdidas, "tabelas que perderam linhas na migração");
        try (Connection b = DriverManager.getConnection(urlB, "sa", "")) {
            assertTrue(Banco.contar(b, "partida") >= 1002, "as mil partidas não estão no banco migrado");
            assertTrue(Banco.contar(b, "lance") >= 2, "os lances não estão no banco migrado");
        }
    }

    @Test
    void aPartidaAntigaAbreEContinua() {
        assertTrue(doBaralho > 0, "falta a migração do baralho");
        Cliente ana2 = Cliente.deNovo(depois.url(), ana);
        Cliente beto2 = Cliente.deNovo(depois.url(), beto);
        var r = ana2.get("/api/v1/partidas/" + contraOComputador);
        assertEquals(200, r.status(), r::toString);
        assertEquals("padrao", r.texto("variante"));
        Partidas.jogar(ana2, contraOComputador, 1, "23-19");
        var p = beto2.get("/api/v1/partidas/" + comDoisLances);
        assertEquals(2, p.json().get("numero").asInt(), "a partida com dois lances voltou com " + p);
        Partidas.jogar(ana2, comDoisLances, 3, "22-18");
    }

    // ---- limites

    @Test
    void aColunaNovaNaoFicaNulaNasPartidasAntigas() throws SQLException {
        assertTrue(doBaralho > 0, "falta a migração do baralho");
        try (Connection b = DriverManager.getConnection(urlB, "sa", "")) {
            Set<String> novas = Banco.colunas(b, "partida");
            novas.removeAll(colunasAntes);
            assertFalse(novas.isEmpty(), "a migração do baralho não trouxe coluna nova na partida");
            for (String coluna : novas) {
                try (Statement s = b.createStatement();
                     ResultSet r = s.executeQuery("select count(*) from partida where " + coluna + " is null")) {
                    r.next();
                    assertEquals(0, r.getLong(1), "a coluna nova " + coluna + " ficou nula nas partidas antigas");
                }
            }
        }
    }

    @Test
    void aPartidaAbandonadaAntesContinuaEncerrada() {
        assertTrue(doBaralho > 0, "falta a migração do baralho");
        Cliente ana2 = Cliente.deNovo(depois.url(), ana);
        Partidas.confereProblema(Partidas.damas(ana2, abandonada, 1, "23-19"), 409);
    }

    @Test
    void aArenaReligadaNaoAplicaNadaDeNovo() throws SQLException {
        assertTrue(doBaralho > 0, "falta a migração do baralho");
        try (Connection b = DriverManager.getConnection(urlB, "sa", "")) {
            long linhas = Banco.contar(b, "flyway_schema_history");
            depois.close();
            depois = Servidores.spring("spring.datasource.url=" + urlB);
            assertEquals(linhas, Banco.contar(b, "flyway_schema_history"), "a Arena religada aplicou migração de novo");
            try (Statement s = b.createStatement();
                 ResultSet r = s.executeQuery("select count(*) from flyway_schema_history where not success")) {
                r.next();
                assertEquals(0, r.getLong(1), "há migração que falhou no histórico");
            }
        }
    }

    // ---- inválido

    @Test
    void umaMigracaoAplicadaQueMudouImpedeAArenaDeSubir() throws SQLException {
        String urlC = "jdbc:h2:file:" + pasta.resolve("c") + H2;
        Flyway.configure().dataSource(urlC, "sa", "").load().migrate();
        try (Connection c = DriverManager.getConnection(urlC, "sa", ""); Statement s = c.createStatement()) {
            // como se alguém tivesse editado a V1 depois de aplicada: a soma de verificação não bate mais
            s.executeUpdate("update flyway_schema_history set checksum = checksum + 1 where version = '1'");
        }
        assertThrows(Exception.class, () -> Servidores.spring("spring.datasource.url=" + urlC).close(),
                "a Arena subiu com uma migração aplicada que mudou: não desligue a validação do Flyway");
    }
}
