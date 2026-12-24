package cap17;

import static apoio.Partidas.confereProblema;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Resposta;
import apoio.Servidores;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cap. 17: cadastro com a senha em hash com sal. A senha nunca volta e nunca fica em texto no banco.
 * Entrar com a senha (POST /sessoes) é o cap. 18.
 */
class Cap17Test {

    static final String SENHA = "fubá-com-café-1";
    static Servidores.Ligado arena;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring();
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    // ---- normais

    @Test
    void oCadastroVira201EUmPerfilPublico() {
        String a = apelido("ana");
        Resposta r = manda(pedido(a, SENHA, "Escola do Clube"));
        assertEquals(201, r.status(), r::toString);
        for (Resposta p : List.of(r, perfil(a))) {
            assertEquals(a, p.texto("apelido"));
            assertEquals("jogador", p.texto("papel"));
            assertEquals("Escola do Clube", p.texto("escola"));
            assertTrue(p.json().has("elo"), p::toString);
        }
    }

    @Test
    void aSenhaEOEmailNuncaVoltam() {
        String a = apelido("ana");
        for (Resposta r : List.of(cadastrar(a, SENHA), perfil(a))) {
            String corpo = r.corpo().toLowerCase();
            for (String proibido : List.of(SENHA, "senha", "hash", "clube.test", "$2"))
                assertFalse(corpo.contains(proibido), "a resposta mostra \"" + proibido + "\": " + r);
        }
    }

    @Test
    void duasSenhasIguaisDaoHashesDiferentes() throws Exception {
        String a = apelido("ana");
        String b = apelido("beto");
        assertEquals(201, cadastrar(a, "mesma-senha-123").status());
        assertEquals(201, cadastrar(b, "mesma-senha-123").status());
        Map<String, String> daAna = linha(a);
        Map<String, String> doBeto = linha(b);
        daAna.forEach((coluna, v) -> assertFalse(v.contains("mesma-senha-123"), "a senha ficou em texto na coluna " + coluna));
        assertTrue(daAna.keySet().stream().anyMatch(c -> daAna.get(c).length() >= 40 && doBeto.get(c).length() >= 40
                        && !daAna.get(c).equals(doBeto.get(c))),
                "não achei uma coluna com o hash (40 caracteres ou mais, diferente nas duas contas): " + daAna.keySet());
    }

    // ---- limites

    @Test
    void osMenoresEOsMaioresValem() {
        String curto = Long.toString(System.nanoTime() % 40_000 + 1296, 36);   // três caracteres
        assertEquals(201, cadastrar(curto, "8letras_").status());
        assertEquals(201, cadastrar(apelido("a_2") + "x".repeat(20 - apelido("a_2").length()), SENHA).status());
        assertEquals(201, cadastrar(apelido("ana"), "três palavras e um espaço").status());
    }

    @Test
    void aSenhaCompridaDemaisE400ENaoUmTropeco() {
        assertEquals(201, cadastrar(apelido("ana"), "a".repeat(72)).status());
        String a = apelido("ana");
        Resposta r = cadastrar(a, "ç".repeat(37));      // 37 caracteres, 74 bytes
        // quem usa um algoritmo sem o limite do bcrypt pode aceitar; ninguém pode responder 500
        assertTrue(r.status() == 201 || r.status() == 400, r::toString);
        if (r.status() == 400) assertEquals(404, perfil(a).status());
    }

    @Test
    void doisCadastrosAoMesmoTempoSoUmFica() {
        for (int volta = 0; volta < 5; volta++) {
            String a = apelido("ana");
            List<CompletableFuture<Integer>> pedidos = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                String senha = SENHA + i;
                pedidos.add(CompletableFuture.supplyAsync(() -> cadastrar(a, senha).status()));
            }
            List<Integer> status = pedidos.stream().map(CompletableFuture::join).sorted().toList();
            assertEquals(List.of(201, 409, 409, 409), status);
        }
    }

    // ---- inválidos

    @Test
    void oApelidoEDeQuemChegouPrimeiro() throws Exception {
        String a = apelido("ana");
        assertEquals(201, manda(pedido(a, SENHA, "a primeira")).status());
        Map<String, String> antes = linha(a);
        Resposta r = manda(pedido(a, "outra-senha-123", "a segunda"));
        confereProblema(r, 409);
        assertEquals("/erros/apelido-em-uso", r.texto("type"));
        assertEquals(antes, linha(a), "a segunda tentativa mexeu na conta da primeira");
    }

    @Test
    void oCadastroTortoE400ENaoCriaConta() {
        String a = apelido("ana");
        List<String> tortos = new ArrayList<>(List.of(
                corpo(a, "ana@clube.test", "curta_7"),
                corpo(a, "ana.clube.test", SENHA),
                corpo(a, "", SENHA),
                "{\"apelido\":\"" + a + "\",\"email\":\"ana@clube.test\"}",
                "{\"apelido\":\"" + a + "\",\"senha\":\"" + SENHA + "\"}",
                "{\"email\":\"ana@clube.test\",\"senha\":\"" + SENHA + "\"}"));
        for (String ruim : List.of("an", "a".repeat(21), "Ana_Maria", "ana maria", "ana-maria", "joão"))
            tortos.add(corpo(ruim, "ana@clube.test", SENHA));
        for (String torto : tortos) {
            Resposta r = manda(torto);
            confereProblema(r, 400);
            assertFalse(r.corpo().contains(SENHA) || r.corpo().contains("curta_7"), "o erro repete a senha: " + r);
        }
        assertEquals(404, perfil(a).status(), "um cadastro recusado criou a conta");
    }

    @Test
    void oPerfilDeQuemNaoExisteE404() {
        confereProblema(perfil(apelido("ninguem")), 404);
    }

    // ---- apoio

    static String apelido(String nome) {
        return nome + "_" + UUID.randomUUID().toString().substring(0, 8);
    }

    static String corpo(String apelido, String email, String senha) {
        return "{\"apelido\":\"" + apelido + "\",\"email\":\"" + email + "\",\"senha\":\"" + senha + "\"}";
    }

    static String pedido(String apelido, String senha, String escola) {
        return JsonMapper.builder().build().writeValueAsString(
                Map.of("apelido", apelido, "email", apelido + "@clube.test", "senha", senha, "escola", escola));
    }

    static Resposta manda(String corpo) {
        return Cliente.anonimo(arena.url()).post("/api/v1/jogadores", corpo);
    }

    static Resposta cadastrar(String apelido, String senha) {
        return manda(corpo(apelido, apelido + "@clube.test", senha));
    }

    static Resposta perfil(String apelido) {
        return Cliente.anonimo(arena.url()).get("/api/v1/jogadores/" + apelido);
    }

    /** A linha da conta na tabela jogador, coluna por coluna. */
    static Map<String, String> linha(String apelido) throws SQLException {
        try (Connection c = arena.bean(DataSource.class).getConnection(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("select * from jogador where apelido = '" + apelido + "'")) {
            assertTrue(r.next(), "a tabela jogador não tem " + apelido);
            ResultSetMetaData m = r.getMetaData();
            Map<String, String> linha = new LinkedHashMap<>();
            for (int i = 1; i <= m.getColumnCount(); i++) linha.put(m.getColumnName(i), String.valueOf(r.getObject(i)));
            return linha;
        }
    }
}
