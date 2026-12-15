package cap31;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 31: publicação, logs e métricas. /actuator/health é aberto e diz UP; as métricas pedem admin e trazem
 * arena.partidas.ao.vivo; cada pedido vira uma linha de log com o caminho e o status, e nem a senha nem o
 * token aparecem no log. O logger dos pedidos se chama arena.pedidos.
 */
class Cap31Test {

    static Servidores.Ligado arena;
    static String nomeDaAdmin = "diretora_" + Long.toString(System.nanoTime() % 1_000_000, 36);
    static Cliente admin;

    @BeforeAll
    static void ligar() {
        // os testes deixam o log em WARN; aqui o log dos pedidos (arena.pedidos) volta para INFO
        arena = Servidores.spring("arena.admins=" + nomeDaAdmin, "logging.level.arena.pedidos=INFO");
        admin = Cliente.jogadorComApelidoExato(arena.url(), nomeDaAdmin);
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static double aoVivo() {
        Resposta r = admin.get("/actuator/metrics/arena.partidas.ao.vivo");
        assertEquals(200, r.status(), r::toString);
        JsonNode medidas = r.json().get("measurements");
        return medidas.get(0).get("value").asDouble();
    }

    /** Roda o trecho guardando tudo o que sai no console (onde o Spring escreve o log). */
    static String logDe(Callable<?> trecho) throws Exception {
        PrintStream antes = System.out;
        ByteArrayOutputStream guardado = new ByteArrayOutputStream();
        PrintStream duplo = new PrintStream(new java.io.OutputStream() {
            @Override
            public void write(int b) {
                guardado.write(b);
                antes.write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                guardado.write(b, off, len);
                antes.write(b, off, len);
            }
        }, true, StandardCharsets.UTF_8);
        System.setOut(duplo);
        try {
            trecho.call();
            Thread.sleep(200);
        } finally {
            System.setOut(antes);
        }
        return guardado.toString(StandardCharsets.UTF_8);
    }

    @Test
    void aSaudeEAbertaEDizUp() {
        Resposta r = Cliente.anonimo(arena.url()).get("/actuator/health");
        assertEquals(200, r.status());
        assertEquals("UP", r.texto("status"));
    }

    @Test
    void asMetricasSaoSoParaAdmin() {
        assertEquals(401, Cliente.anonimo(arena.url()).get("/actuator/metrics").status());
        assertEquals(403, Cliente.jogador(arena.url(), "ana").get("/actuator/metrics").status());
        assertEquals(200, admin.get("/actuator/metrics").status());
    }

    @Test
    void aMetricaContaAsPartidasAoVivo() {
        double antes = aoVivo();
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        String id1 = Partidas.damas(ana, beto);
        String id2 = Partidas.xadrez(ana, beto);
        assertEquals(antes + 2, aoVivo(), 0.0);
        assertEquals(200, beto.post("/api/v1/partidas/" + id1 + "/abandono", null).status());
        assertEquals(antes + 1, aoVivo(), 0.0, "a partida que acabou sai da conta");
        assertEquals(200, beto.post("/api/v1/partidas/" + id2 + "/abandono", null).status());
        assertEquals(antes, aoVivo(), 0.0);
    }

    @Test
    void cadaPedidoViraUmaLinhaDeLogSemSenhaNemToken() throws Exception {
        String[] token = new String[1];
        String apelido = "logado_" + Long.toString(System.nanoTime() % 1_000_000, 36);
        String senha = "minha-senha-secreta-31";
        String log = logDe(() -> {
            Cliente anonimo = Cliente.anonimo(arena.url());
            assertEquals(201, anonimo.post("/api/v1/jogadores",
                    "{\"apelido\":\"" + apelido + "\",\"email\":\"" + apelido + "@clube.test\",\"senha\":\"" + senha + "\"}").status());
            Resposta entrada = anonimo.post("/api/v1/sessoes", "{\"apelido\":\"" + apelido + "\",\"senha\":\"" + senha + "\"}");
            assertEquals(200, entrada.status());
            token[0] = entrada.texto("token");
            assertEquals(401, anonimo.post("/api/v1/sessoes", "{\"apelido\":\"" + apelido + "\",\"senha\":\"errada-" + senha + "\"}").status());
            Partidas.contraComputador(Cliente.jogador(arena.url(), "ana"));
            return null;
        });
        assertFalse(log.contains(senha), "a senha apareceu no log");
        assertFalse(log.contains(token[0]), "o token apareceu no log");
        assertFalse(log.contains(token[0].substring(0, 20)), "um pedaço do token apareceu no log");
        assertTrue(log.lines().anyMatch(l -> l.contains("/api/v1/sessoes") && l.contains("200")),
                "falta a linha de log do pedido de entrada, com o caminho e o status");
        assertTrue(log.lines().anyMatch(l -> l.contains("/api/v1/partidas") && l.contains("201")),
                "falta a linha de log da partida criada");
    }
}
