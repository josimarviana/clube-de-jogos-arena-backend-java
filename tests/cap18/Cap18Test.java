package cap18;

import static apoio.Partidas.confereProblema;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.ArenaCompartilhada;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cap. 18: JWT. Dizer o apelido no cabeçalho não basta mais: quem joga mostra o token. */
class Cap18Test {

    static final ArenaCompartilhada ARENA = new ArenaCompartilhada();

    @AfterAll
    static void desligar() {
        ARENA.desligarDeVez();
    }

    // ---- normais

    @Test
    void aSenhaCertaDaToken() throws Exception {
        Cliente ana = jogador("ana");
        Resposta certa = entrar(ana.apelido(), Cliente.SENHA);
        assertEquals(200, certa.status(), certa::toString);
        assertNotNull(certa.texto("token"), certa::toString);
        String[] partes = certa.texto("token").split("\\.");
        assertEquals(3, partes.length, "um JWT assinado tem três partes separadas por ponto");
        JsonNode dados = ler(partes[1]);
        assertDoesNotThrow(() -> UUID.fromString(dados.get("sub").asString()), "o sub do token é o código do jogador");
        Instant expira = Instant.parse(certa.texto("expiraEm"));
        assertTrue(expira.isAfter(Instant.now()), "o token já nasceu vencido: " + expira);
        assertEquals(dados.get("exp").asLong(), expira.getEpochSecond(), "expiraEm e o exp do token dizem a mesma hora");
        assertFalse(certa.corpo().contains(Cliente.SENHA) || dados.toString().contains(Cliente.SENHA), "a senha não vai no token");
    }

    @Test
    void assistirContinuaLivre() {
        Cliente ana = jogador("ana");
        String id = Partidas.contraComputador(ana);
        Cliente visita = Cliente.anonimo(ARENA.ligado().url());
        for (String caminho : List.of("/partidas", "/partidas/" + id, "/partidas/" + id + "/lances", "/jogadores/" + ana.apelido()))
            assertEquals(200, visita.get("/api/v1" + caminho).status(), caminho);
    }

    // ---- a entrada recusada

    @Test
    void aRecusaNaoDizOQueErrou() {
        Cliente ana = jogador("ana");
        Resposta senhaErrada = entrar(ana.apelido(), "senha-ruim-123");
        Resposta ninguem = entrar("ninguem_aqui", Cliente.SENHA);
        for (Resposta r : List.of(senhaErrada, ninguem)) {
            confereProblema(r, 401);
            assertEquals("/erros/entrada-recusada", r.texto("type"));
        }
        assertEquals(senhaErrada.texto("detail"), ninguem.texto("detail"), "a mensagem conta se o apelido existe");
    }

    @Test
    void entradaTortaDa400() {
        Cliente visita = Cliente.anonimo(ARENA.ligado().url());
        for (String corpo : List.of("{}", "{\"apelido\":\"ana\"}", "{\"senha\":\"" + Cliente.SENHA + "\"}", "{"))
            assertEquals(400, visita.post("/api/v1/sessoes", corpo).status(), corpo);
    }

    // ---- quem joga

    @Test
    void semTokenDa401() throws Exception {
        Cliente ana = jogador("ana");
        String id = Partidas.damas(ana, jogador("beto"));
        ana.usarToken(null);
        assertEquals(401, Partidas.damas(ana, id, 1, "23-19").status(), "o cabeçalho X-Apelido sozinho não vale mais");
        assertEquals(401, ana.post("/api/v1/partidas/" + id + "/abandono", null).status());
        assertEquals(401, ana.get("/api/v1/partidas/" + id + "/lances-legais").status());
        HttpResponse<String> r = cru(ana.apelido(), null, "/api/v1/partidas", "{\"jogo\":\"damas\"}");
        assertEquals(401, r.statusCode());
        assertTrue(r.headers().firstValue("WWW-Authenticate").orElse("").startsWith("Bearer"), "o 401 diz como se entra: " + r.headers().map());
    }

    @Test
    void tokenDeOutroJogadorNaoJogaNoLugarDele() {
        Cliente ana = jogador("ana");
        Cliente beto = jogador("beto");
        Cliente caio = jogador("caio");
        String id = Partidas.damas(ana, beto);
        assertEquals(403, Partidas.damas(caio, id, 1, "23-19").status(), "caio não joga esta partida");
        assertEquals(409, Partidas.damas(beto, id, 1, "23-19").status(), "com o token do beto, o lance é do beto, e não é a vez dele");
        jogar(ana, id, 1, "23-19");
    }

    @Test
    void oTokenMandaNoCabecalho() throws Exception {
        Cliente ana = jogador("ana");
        Cliente caio = jogador("caio");
        String id = Partidas.damas(ana, jogador("beto"));
        HttpResponse<String> r = cru(ana.apelido(), caio.token(), "/api/v1/partidas/" + id + "/lances",
                "{\"numero\":1,\"lance\":" + Partidas.lanceDeDamas("23-19") + "}");
        assertEquals(403, r.statusCode(), "o token é do caio, e o X-Apelido diz ana: vale o token");
    }

    @Test
    void quemTrocaDeApelidoContinuaComOMesmoToken() {
        Cliente ana = jogador("ana");
        String novo = ana.apelido() + "_x";
        String id = Partidas.damas(ana, jogador("beto"));
        ARENA.ligado().bean(JdbcClient.class).sql("update jogador set apelido = :novo where apelido = :velho")
                .param("novo", novo).param("velho", ana.apelido()).update();
        jogar(ana, id, 1, "23-19");
    }

    // ---- tokens que não valem

    @Test
    void tokenAdulteradoDa401() {
        Cliente ana = jogador("ana");
        Cliente caio = jogador("caio");
        String id = Partidas.damas(ana, jogador("beto"));
        String[] p = caio.token().split("\\.");
        String daAna = emBase64(textoDe(p[1]).replace(caio.codigo(), ana.codigo()));
        assertNotEquals(p[1], daAna, "a adulteração trocou alguma coisa");
        for (String t : List.of(
                p[0] + "." + daAna + "." + p[2],                                        // trocou o dono e manteve a assinatura
                p[0] + "." + p[1] + "." + (p[2].startsWith("AAA") ? "BBB" : "AAA") + p[2].substring(3),
                p[0] + "." + p[1],
                "isto-nao-e-um-token")) {
            ana.usarToken(t);
            assertEquals(401, Partidas.damas(ana, id, 1, "23-19").status(), t);
        }
    }

    @Test
    void tokenSemAssinaturaOuDeOutraChaveDa401() throws Exception {
        Cliente ana = jogador("ana");
        String id = Partidas.contraComputador(ana);
        String dados = ana.token().split("\\.")[1];
        String semAlgoritmo = emBase64("{\"alg\":\"none\"}") + "." + dados + ".";
        String corpo = emBase64("{\"alg\":\"HS256\"}") + "." + dados;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("uma-chave-inventada-por-quem-ataca".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String outraChave = corpo + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(corpo.getBytes(StandardCharsets.US_ASCII)));
        for (String t : List.of(semAlgoritmo, outraChave)) {
            ana.usarToken(t);
            assertEquals(401, Partidas.damas(ana, id, 1, "23-19").status(), t);
        }
    }

    @Test
    void tokenVencidoDa401() throws Exception {
        try (var arena = Servidores.spring("arena.jwt.validade=PT4S")) {
            Cliente ana = Cliente.jogador(arena.url(), "ana");
            String id = Partidas.contraComputador(ana);
            Thread.sleep(4200);
            assertEquals(401, Partidas.damas(ana, id, 1, "23-19").status());
            Cliente deNovo = Cliente.deNovo(arena.url(), ana);
            jogar(deNovo, id, 1, "23-19");
        }
    }

    // ---- apoio

    static Cliente jogador(String nome) {
        return Cliente.jogador(ARENA.ligado().url(), nome);
    }

    static Resposta entrar(String apelido, String senha) {
        return Cliente.anonimo(ARENA.ligado().url()).post("/api/v1/sessoes",
                "{\"apelido\":\"" + apelido + "\",\"senha\":\"" + senha + "\"}");
    }

    /** Um pedido com o X-Apelido de um e o token de outro, e com os cabeçalhos da resposta à mão. */
    static HttpResponse<String> cru(String apelido, String token, String caminho, String corpo) throws Exception {
        HttpRequest.Builder p = HttpRequest.newBuilder(URI.create(ARENA.ligado().url() + caminho))
                .header("Content-Type", "application/json").header("X-Apelido", apelido)
                .POST(HttpRequest.BodyPublishers.ofString(corpo));
        if (token != null) p.header("Authorization", "Bearer " + token);
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(p.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    static String textoDe(String parte) {
        return new String(Base64.getUrlDecoder().decode(parte), StandardCharsets.UTF_8);
    }

    static JsonNode ler(String parte) {
        return JsonMapper.builder().build().readTree(textoDe(parte));
    }

    static String emBase64(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
