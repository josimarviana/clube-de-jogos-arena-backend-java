package apoio;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Olhar e copiar as tabelas da Arena por JDBC, sem saber que colunas você criou (caps. 12 e 15). */
public final class Banco {

    private Banco() {
    }

    public static long contar(Connection c, String tabela) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("select count(*) from " + tabela)) {
            r.next();
            return r.getLong(1);
        }
    }

    public static List<String> tabelas(Connection c) throws SQLException {
        List<String> t = new ArrayList<>();
        try (ResultSet r = c.getMetaData().getTables(null, "public", "%", new String[] {"TABLE", "BASE TABLE"})) {
            while (r.next()) {
                String nome = r.getString("TABLE_NAME").toLowerCase(Locale.ROOT);
                if (!nome.equals("flyway_schema_history")) t.add(nome);
            }
        }
        return t;
    }

    public static Set<String> colunas(Connection c, String tabela) throws SQLException {
        Set<String> s = new LinkedHashSet<>();
        DatabaseMetaData m = c.getMetaData();
        try (ResultSet r = m.getColumns(null, "public", tabela, "%")) {
            while (r.next()) s.add(r.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
        }
        return s;
    }

    /** Copia de A para B as colunas que existem nos dois, tabela por tabela, até as chaves estrangeiras deixarem. */
    public static void copiar(Connection a, Connection b) throws SQLException {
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
