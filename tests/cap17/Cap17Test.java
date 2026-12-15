package cap17;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Resposta;
import apoio.Servidores;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Cap. 17: cadastro com a senha em hash com sal. A senha nunca volta e nunca fica em texto no banco. */
class Cap17Test {

    static Servidores.Ligado arena;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring();
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    Resposta cadastrar(String apelido, String email, String senha) {
        return Cliente.anonimo(arena.url()).post("/api/v1/jogadores",
                "{\"apelido\":\"" + apelido + "\",\"email\":\"" + email + "\",\"senha\":\"" + senha + "\"}");
    }

    static String apelido(String nome) {
        return nome + "_" + Long.toString(System.nanoTime() % 1_000_000, 36);
    }

    @Test
    void aSenhaNuncaVoltaNaResposta() {
        String a = apelido("ana");
        Resposta r = cadastrar(a, a + "@clube.test", "fubá-com-café-1");
        assertEquals(201, r.status(), r::toString);
        assertFalse(r.corpo().contains("fubá-com-café-1"));
        assertFalse(r.corpo().toLowerCase().contains("senha"), r::toString);
        Resposta perfil = Cliente.anonimo(arena.url()).get("/api/v1/jogadores/" + a);
        assertEquals(200, perfil.status(), perfil::toString);
        assertFalse(perfil.corpo().toLowerCase().contains("senha"));
    }

    @Test
    void duasSenhasIguaisDaoHashesDiferentes() throws Exception {
        String a = apelido("ana");
        String b = apelido("beto");
        assertEquals(201, cadastrar(a, a + "@clube.test", "mesma-senha-123").status());
        assertEquals(201, cadastrar(b, b + "@clube.test", "mesma-senha-123").status());
        Map<String, List<String>> porColuna = new TreeMap<>();
        try (Connection c = arena.bean(DataSource.class).getConnection(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("select * from jogador")) {
            ResultSetMetaData m = r.getMetaData();
            while (r.next()) {
                List<String> valores = new ArrayList<>();
                for (int i = 1; i <= m.getColumnCount(); i++) valores.add(String.valueOf(r.getObject(i)));
                if (!valores.contains(a) && !valores.contains(b)) continue;
                for (int i = 1; i <= m.getColumnCount(); i++) {
                    String v = String.valueOf(r.getObject(i));
                    assertFalse(v.contains("mesma-senha-123"), "a senha ficou em texto na coluna " + m.getColumnName(i));
                    porColuna.computeIfAbsent(m.getColumnName(i), k -> new ArrayList<>()).add(v);
                }
            }
        }
        boolean achouHash = porColuna.values().stream()
                .anyMatch(v -> v.size() == 2 && v.get(0).length() >= 40 && v.get(1).length() >= 40 && !v.get(0).equals(v.get(1)));
        assertTrue(achouHash, "não achei uma coluna com o hash (40 caracteres ou mais, diferente nas duas contas): " + porColuna.keySet());
    }

    @Test
    void apelidoRepetidoERecusado() {
        String a = apelido("ana");
        assertEquals(201, cadastrar(a, a + "@clube.test", "senha-boa-123").status());
        assertEquals(409, cadastrar(a, "outra@clube.test", "senha-boa-123").status());
    }

    @Test
    void senhaCurtaEEmailSemArrobaSaoRecusados() {
        assertEquals(400, cadastrar(apelido("ana"), "ana@clube.test", "curta").status());
        assertEquals(400, cadastrar(apelido("ana"), "ana.clube.test", "senha-boa-123").status());
    }

    @Test
    void entrarComASenhaErradaNaoDaToken() {
        String a = apelido("ana");
        cadastrar(a, a + "@clube.test", "senha-boa-123");
        Resposta errada = Cliente.anonimo(arena.url()).post("/api/v1/sessoes", "{\"apelido\":\"" + a + "\",\"senha\":\"senha-ruim-123\"}");
        assertEquals(401, errada.status(), errada::toString);
        Resposta certa = Cliente.anonimo(arena.url()).post("/api/v1/sessoes", "{\"apelido\":\"" + a + "\",\"senha\":\"senha-boa-123\"}");
        assertEquals(200, certa.status(), certa::toString);
        assertNotEquals(null, certa.texto("token"));
    }
}
