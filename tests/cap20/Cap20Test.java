package cap20;

import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import aluno.websocket.AoVivo;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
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
    static final int PRAZO = 5;   // segundos: quanto o teste espera por uma mensagem

    Cliente ana;
    Cliente beto;
    String id;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring();
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    @BeforeEach
    void umaPartidaDeAnaContraBeto() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        id = Partidas.damas(ana, beto);
    }

    /** Uma tela ligada na partida, sem token: guarda o que chega e com que código a conexão fechou. */
    static final class Tela extends TextWebSocketHandler implements AutoCloseable {
        final BlockingQueue<String> chegou = new LinkedBlockingQueue<>();
        final CompletableFuture<CloseStatus> fechou = new CompletableFuture<>();
        final WebSocketSession sessao;

        Tela(String partida) throws Exception {
            String ws = arena.url().replace("http://", "ws://") + "/ws/partidas/" + partida;
            sessao = new StandardWebSocketClient().execute(this, null, URI.create(ws)).get(PRAZO, TimeUnit.SECONDS);
        }

        @Override
        protected void handleTextMessage(WebSocketSession s, TextMessage m) {
            chegou.add(m.getPayload());
        }

        @Override
        public void afterConnectionClosed(WebSocketSession s, CloseStatus motivo) {
            fechou.complete(motivo);
        }

        JsonNode proximo() throws Exception {
            String msg = chegou.poll(PRAZO, TimeUnit.SECONDS);
            assertNotNull(msg, "nada chegou pelo WebSocket em " + PRAZO + " s");
            return JSON.readTree(msg);
        }

        void maisNada() throws Exception {
            assertNull(chegou.poll(300, TimeUnit.MILLISECONDS), "chegou uma mensagem a mais");
        }

        @Override
        public void close() throws Exception {
            sessao.close();
        }
    }

    static String texto(JsonNode evento) {
        return evento.get("lance").get("lance").get("texto").asString();
    }

    static void esperar(BooleanSupplier condicao, String oQue) throws InterruptedException {
        long limite = System.nanoTime() + Duration.ofSeconds(PRAZO).toNanos();
        while (!condicao.getAsBoolean() && System.nanoTime() < limite) Thread.sleep(20);
        assertTrue(condicao.getAsBoolean(), oQue + ": não aconteceu em " + PRAZO + " s");
    }

    @Test
    void oAdversarioRecebeOLanceSemPedir() throws Exception {
        try (Tela tela = new Tela(id + "?depois=0")) {
            tela.maisNada();
            jogar(ana, id, 1, "23-19");
            JsonNode e = tela.proximo();
            assertEquals("lance", e.get("tipo").asString());
            assertEquals(1, e.get("numero").asInt());
            assertEquals("23-19", texto(e));
        }
    }

    @Test
    void quemChegaDepoisRecebeOQueJaAconteceu() throws Exception {
        jogar(ana, id, 1, "23-19");
        jogar(beto, id, 2, "9-14");
        try (Tela tela = new Tela(id + "?depois=1")) {
            assertEquals("9-14", texto(tela.proximo()), "depois=1 manda só o segundo evento");
            tela.maisNada();
        }
    }

    @Test
    void semDepoisVemAHistoriaTodaEEmSeguidaONovo() throws Exception {
        jogar(ana, id, 1, "23-19");
        jogar(beto, id, 2, "9-14");
        try (Tela tela = new Tela(id)) {
            assertEquals("23-19", texto(tela.proximo()));
            assertEquals("9-14", texto(tela.proximo()));
            jogar(ana, id, 3, "22-18");
            assertEquals("22-18", texto(tela.proximo()));
            tela.maisNada();
        }
    }

    @Test
    void todasAsTelasRecebemOMesmoNaMesmaOrdem() throws Exception {
        List<Tela> telas = new ArrayList<>();
        for (int i = 0; i < 10; i++) telas.add(new Tela(id + "?depois=0"));
        String[] lances = Partidas.ABERTURA_COM_CAPTURA_DUPLA;
        for (int i = 0; i < lances.length; i++) jogar(i % 2 == 0 ? ana : beto, id, i + 1, lances[i]);
        JsonNode eventos = ana.get("/api/v1/partidas/" + id + "/eventos?depois=0").json();
        for (Tela tela : telas) {
            for (int i = 0; i < lances.length; i++)
                assertEquals(eventos.get(i), tela.proximo(), "a mesma mensagem do GET .../eventos");
            tela.maisNada();
            tela.close();
        }
    }

    @Test
    void oFimTambemChega() throws Exception {
        try (Tela tela = new Tela(id)) {
            jogar(ana, id, 1, "23-19");
            tela.proximo();
            assertEquals(200, beto.post("/api/v1/partidas/" + id + "/abandono", null).status());
            JsonNode fim = tela.proximo();
            assertEquals("fim", fim.get("tipo").asString());
            assertEquals("abandono", fim.get("situacao").get("motivo").asString());
            assertEquals(0, fim.get("situacao").get("vencedores").get(0).asInt());
        }
    }

    @Test
    void oLanceDeUmaPartidaNaoVaiParaOutra() throws Exception {
        String outra = Partidas.damas(ana, beto);
        try (Tela tela = new Tela(id); Tela daOutra = new Tela(outra)) {
            jogar(ana, outra, 1, "22-18");
            assertEquals(outra, daOutra.proximo().get("partida").asString());
            tela.maisNada();
        }
    }

    @Test
    void aDesconexaoELimpa() throws Exception {
        AoVivo aoVivo = arena.bean(AoVivo.class);
        esperar(() -> aoVivo.conexoes() == 0, "as conexões dos outros testes saírem da lista");
        Tela fica = new Tela(id), sai = new Tela(id);
        esperar(() -> aoVivo.conexoes() == 2, "as duas conexões entrarem na lista");
        sai.close();
        esperar(() -> aoVivo.conexoes() == 1, "a conexão fechada sair da lista");
        fica.close();
        esperar(() -> aoVivo.conexoes() == 0, "a lista ficar vazia");
    }

    @Test
    void quemSaiuNaoAtrapalhaQuemJoga() throws Exception {
        try (Tela fica = new Tela(id)) {
            Tela sai = new Tela(id);
            jogar(ana, id, 1, "23-19");
            sai.proximo();
            sai.close();
            jogar(beto, id, 2, "9-14");     // 201, com ou sem gente que saiu
            jogar(ana, id, 3, "22-18");
            for (String lance : List.of("23-19", "9-14", "22-18")) assertEquals(lance, texto(fica.proximo()));
        }
    }

    @Test
    void partidaQueNaoExisteFechaAConexao() throws Exception {
        for (String nada : List.of("00000000-0000-4000-8000-000000000000", "sete", "x".repeat(200))) {
            Tela tela = new Tela(nada);
            CloseStatus motivo = tela.fechou.get(PRAZO, TimeUnit.SECONDS);
            assertTrue(motivo.getCode() != CloseStatus.NORMAL.getCode(), "fechar com 1000 diz que deu tudo certo: " + motivo);
            assertEquals(0, tela.chegou.size());
        }
    }

    @Test
    void peloWebSocketNinguemJoga() throws Exception {
        try (Tela tela = new Tela(id)) {
            tela.sessao.sendMessage(new TextMessage("{\"numero\":1,\"lance\":" + Partidas.lanceDeDamas("23-19") + "}"));
            tela.maisNada();
            assertEquals(0, ana.get("/api/v1/partidas/" + id).json().get("numero").asInt());
            jogar(ana, id, 1, "22-18");
            assertEquals("22-18", texto(tela.proximo()), "e a conexão segue ouvindo");
        }
    }
}
