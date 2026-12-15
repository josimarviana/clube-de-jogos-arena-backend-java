package cap20;

import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import aluno.websocket.AoVivo;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cap. 20: o WebSocket da partida (/ws/partidas/{id}?depois=N). Quem assiste recebe o lance sem pedir. */
class Cap20Test {

    static Servidores.Ligado arena;
    static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring();
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static WebSocketSession conectar(String id, int depois, BlockingQueue<String> chegou) throws Exception {
        String ws = arena.url().replace("http://", "ws://") + "/ws/partidas/" + id + "?depois=" + depois;
        return new StandardWebSocketClient().execute(new TextWebSocketHandler() {
            @Override
            protected void handleTextMessage(WebSocketSession s, TextMessage m) {
                chegou.add(m.getPayload());
            }
        }, null, URI.create(ws)).get(5, TimeUnit.SECONDS);
    }

    @Test
    void oAdversarioRecebeOLanceSemPedir() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        BlockingQueue<String> chegou = new LinkedBlockingQueue<>();
        WebSocketSession s = conectar(id, 0, chegou);
        jogar(ana, id, 1, "23-19");
        String msg = chegou.poll(5, TimeUnit.SECONDS);
        assertNotNull(msg, "nada chegou pelo WebSocket");
        JsonNode e = JSON.readTree(msg);
        assertEquals("lance", e.get("tipo").asString());
        assertEquals("23-19", e.get("lance").get("lance").get("texto").asString());
        s.close();
    }

    @Test
    void quemChegaDepoisRecebeOQueJaAconteceu() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        jogar(ana, id, 1, "23-19");
        jogar(beto, id, 2, "9-14");
        BlockingQueue<String> chegou = new LinkedBlockingQueue<>();
        WebSocketSession s = conectar(id, 1, chegou);
        JsonNode e = JSON.readTree(chegou.poll(5, TimeUnit.SECONDS));
        assertEquals("9-14", e.get("lance").get("lance").get("texto").asString(), "depois=1 manda só o segundo evento");
        assertEquals(null, chegou.poll(300, TimeUnit.MILLISECONDS));
        s.close();
    }

    @Test
    void aDesconexaoELimpa() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        AoVivo aoVivo = arena.bean(AoVivo.class);
        int antes = aoVivo.conexoes();
        BlockingQueue<String> chegou = new LinkedBlockingQueue<>();
        WebSocketSession s = conectar(id, 0, chegou);
        esperar(() -> aoVivo.conexoes() == antes + 1);
        s.close();
        esperar(() -> aoVivo.conexoes() == antes);
        assertEquals(antes, aoVivo.conexoes(), "a conexão fechada continuou na lista");
    }

    static void esperar(java.util.function.BooleanSupplier condicao) throws InterruptedException {
        long limite = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!condicao.getAsBoolean() && System.nanoTime() < limite) Thread.sleep(20);
        assertTrue(condicao.getAsBoolean(), "a condição não aconteceu em 5 s");
    }
}
