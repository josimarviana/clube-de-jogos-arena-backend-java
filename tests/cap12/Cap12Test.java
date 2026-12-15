package cap12;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Cap. 12: Flyway. O baralho pede colunas novas na partida (variante e regra), e elas chegam numa migração
 * nova, cuja descrição tem a palavra "baralho". Mil partidas gravadas antes dela continuam lá depois.
 *
 * Como o teste faz: grava mil partidas numa Arena atual (banco A); monta um banco B só até a migração anterior
 * à do baralho; copia para B as colunas que B já tem; roda o resto das migrações em B e confere.
 */
class Cap12Test {

    static final String H2 = ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";

    @TempDir
    Path pasta;

    @Test
    void milPartidasAntigasSobrevivemAMigracaoDoBaralho() throws Exception {
        String urlA = "jdbc:h2:file:" + pasta.resolve("a") + H2;
        String urlB = "jdbc:h2:file:" + pasta.resolve("b") + H2;
        String umaPartida;
        Cliente ana;
        try (var arena = Servidores.spring("spring.datasource.url=" + urlA)) {
            ana = Cliente.jogador(arena.url(), "ana");
            umaPartida = Partidas.contraComputador(ana);
            for (int i = 1; i < 1000; i++) Partidas.contraComputador(ana);
        }

        MigrationInfo[] migracoes = Flyway.configure().dataSource(urlA, "sa", "").load().info().applied();
        int k = -1;
        for (int i = 0; i < migracoes.length; i++)
            if (migracoes[i].getDescription().toLowerCase(Locale.ROOT).contains("baralho")) k = i;
        assertTrue(k > 0, "falta uma migração com \"baralho\" na descrição, depois da primeira (ex.: V2__variante_do_baralho.sql)");
        Flyway.configure().dataSource(urlB, "sa", "").target(migracoes[k - 1].getVersion()).load().migrate();

        try (Connection a = DriverManager.getConnection(urlA, "sa", ""); Connection b = DriverManager.getConnection(urlB, "sa", "")) {
            Set<String> colunasAntes = colunas(b, "partida");
            copiar(a, b);
            Flyway.configure().dataSource(urlB, "sa", "").load().migrate();
            assertEquals(contar(a, "partida"), contar(b, "partida"));
            assertTrue(contar(b, "partida") >= 1000);
            Set<String> novas = colunas(b, "partida");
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

        try (var arena = Servidores.spring("spring.datasource.url=" + urlB)) {
            Cliente ana2 = Cliente.deNovo(arena.url(), ana);
            var r = ana2.get("/api/v1/partidas/" + umaPartida);
            assertEquals(200, r.status(), r::toString);
            assertEquals("padrao", r.texto("variante"));
            Partidas.jogar(ana2, umaPartida, 1, "23-19");
        }
    }

    static long contar(Connection c, String tabela) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("select count(*) from " + tabela)) {
            r.next();
            return r.getLong(1);
        }
    }

    static List<String> tabelas(Connection c) throws SQLException {
        List<String> t = new ArrayList<>();
        try (ResultSet r = c.getMetaData().getTables(null, "public", "%", new String[] {"TABLE", "BASE TABLE"})) {
            while (r.next()) {
                String nome = r.getString("TABLE_NAME").toLowerCase(Locale.ROOT);
                if (!nome.equals("flyway_schema_history")) t.add(nome);
            }
        }
        return t;
    }

    static Set<String> colunas(Connection c, String tabela) throws SQLException {
        Set<String> s = new LinkedHashSet<>();
        DatabaseMetaData m = c.getMetaData();
        try (ResultSet r = m.getColumns(null, "public", tabela, "%")) {
            while (r.next()) s.add(r.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
        }
        return s;
    }

    /** Copia de A para B as colunas que existem nos dois, tabela por tabela, até as chaves estrangeiras deixarem. */
    static void copiar(Connection a, Connection b) throws SQLException {
        List<String> faltam = new ArrayList<>(tabelas(b));
        for (int volta = 0; volta < 10 && !faltam.isEmpty(); volta++) {
            for (String tabela : List.copyOf(faltam)) {
                Set<String> comuns = colunas(b, tabela);
                comuns.retainAll(colunas(a, tabela));
                if (comuns.isEmpty()) {
                    faltam.remove(tabela);
                    continue;
                }
                String lista = String.join(", ", comuns);
                String marcas = String.join(", ", comuns.stream().map(x -> "?").toList());
                b.setAutoCommit(false);
                try (Statement s = a.createStatement();
                     ResultSet r = s.executeQuery("select " + lista + " from " + tabela);
                     PreparedStatement p = b.prepareStatement("insert into " + tabela + " (" + lista + ") values (" + marcas + ")")) {
                    while (r.next()) {
                        for (int i = 1; i <= comuns.size(); i++) p.setObject(i, r.getObject(i));
                        p.addBatch();
                    }
                    p.executeBatch();
                    b.commit();
                    faltam.remove(tabela);
                } catch (SQLException chaveEstrangeira) {
                    b.rollback();
                } finally {
                    b.setAutoCommit(true);
                }
            }
        }
        assertTrue(faltam.isEmpty(), "não deu para copiar: " + faltam);
    }
}
