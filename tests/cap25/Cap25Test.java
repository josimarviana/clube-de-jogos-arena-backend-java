package cap25;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 25: o Elo. Todo mundo começa com 1200 em cada jogo; K = 32; o resultado arredonda para o inteiro mais
 * perto. Só contam partidas entre duas contas: contra o computador ou anulada pelo árbitro, ninguém ganha nem perde.
 * Aqui as partidas terminam por abandono (quem abandona perde) e pelo afogamento mais curto que se conhece no xadrez.
 */
class Cap25Test {

    static Servidores.Ligado arena;
    static String arbitro = "juiza_" + Long.toString(System.nanoTime() % 1_000_000, 36);

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring("arena.arbitros=" + arbitro);
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static int elo(Cliente c, String jogo) {
        return Cliente.anonimo(arena.url()).get("/api/v1/jogadores/" + c.apelido()).json().get("elo").get(jogo).asInt();
    }

    /** quem vence abre a partida; o outro abandona */
    static void vence(Cliente vencedor, Cliente perdedor, String jogo) {
        String id = "damas".equals(jogo) ? Partidas.damas(vencedor, perdedor) : Partidas.xadrez(vencedor, perdedor);
        Resposta r = perdedor.post("/api/v1/partidas/" + id + "/abandono", null);
        assertEquals(200, r.status(), r::toString);
    }

    /** O afogamento em dez lances das brancas, atribuído a Sam Loyd: no fim, as pretas não têm lance e não estão em xeque. */
    static final String[] AFOGAMENTO = {"e2e3", "a7a5", "d1h5", "a8a6", "h5a5", "h7h5", "h2h4", "a6h6", "a5c7", "f7f6",
            "c7d7", "e8f7", "d7b7", "d8d3", "b7b8", "d3h7", "b8c8", "f7g6", "c8e6"};

    static void empatam(Cliente brancas, Cliente pretas) {
        String id = Partidas.xadrez(brancas, pretas);
        for (int i = 0; i < AFOGAMENTO.length; i++) {
            String l = AFOGAMENTO[i];
            Resposta r = (i % 2 == 0 ? brancas : pretas).post("/api/v1/partidas/" + id + "/lances", "{\"numero\":" + (i + 1)
                    + ",\"lance\":{\"jogo\":\"xadrez\",\"de\":\"" + l.substring(0, 2) + "\",\"para\":\"" + l.substring(2) + "\"}}");
            assertEquals(201, r.status(), r::toString);
        }
        JsonNode s = brancas.get("/api/v1/partidas/" + id).json().get("situacao");
        assertTrue(s.get("terminou").asBoolean() && s.get("vencedores").isEmpty(), "afogamento é empate: " + s);
    }

    @Test
    void quemNuncaJogouTem1200EmCadaJogo() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        JsonNode elo = Cliente.anonimo(arena.url()).get("/api/v1/jogadores/" + ana.apelido()).json().get("elo");
        assertEquals(1200, elo.get("damas").asInt());
        assertEquals(1200, elo.get("xadrez").asInt());
        assertEquals(1200, elo.get("baralho").asInt());
    }

    @Test
    void vitoriaEntreIguaisValeDezesseisPontos() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        vence(ana, beto, "damas");
        assertEquals(1216, elo(ana, "damas"));
        assertEquals(1184, elo(beto, "damas"));
        assertEquals(1200, elo(ana, "xadrez"), "o Elo é por jogo: o xadrez não mexe");
    }

    @Test
    void ganharDoCampeaoValeMaisQueGanharDoNovato() {
        Cliente campeao = Cliente.jogador(arena.url(), "campeao");
        for (int i = 0; i < 5; i++) vence(campeao, Cliente.jogador(arena.url(), "fregues"), "xadrez");
        Cliente novato = Cliente.jogador(arena.url(), "novato");
        assertTrue(elo(campeao, "xadrez") > 1260, "cinco vitórias seguidas sobem bem: " + elo(campeao, "xadrez"));

        Cliente zeca = Cliente.jogador(arena.url(), "zeca"), lia = Cliente.jogador(arena.url(), "lia");
        vence(zeca, campeao, "xadrez");
        vence(lia, novato, "xadrez");
        int ganhoDoZeca = elo(zeca, "xadrez") - 1200, ganhoDaLia = elo(lia, "xadrez") - 1200;
        assertEquals(16, ganhoDaLia, "contra um novato de 1200, a vitória vale 16");
        assertTrue(ganhoDoZeca > ganhoDaLia, "contra o campeão vale mais: " + ganhoDoZeca + " contra " + ganhoDaLia);
    }

    @Test
    void empateEntreIguaisNaoMuda() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        empatam(ana, beto);
        assertEquals(1200, elo(ana, "xadrez"));
        assertEquals(1200, elo(beto, "xadrez"));
        JsonNode linha = linhaDo(ana, "xadrez");
        assertEquals(1, linha.get("partidas").asInt(), "mas a partida conta");
    }

    @Test
    void empateComOMaisFortePuxaOsDoisParaOMeio() {
        Cliente forte = Cliente.jogador(arena.url(), "forte"), fraco = Cliente.jogador(arena.url(), "fraco");
        vence(forte, Cliente.jogador(arena.url(), "x"), "xadrez");
        vence(forte, Cliente.jogador(arena.url(), "y"), "xadrez");
        int antes = elo(forte, "xadrez");
        empatam(forte, fraco);
        assertTrue(elo(forte, "xadrez") < antes);
        assertTrue(elo(fraco, "xadrez") > 1200);
        assertEquals(antes + 1200, elo(forte, "xadrez") + elo(fraco, "xadrez"), "o que um perde o outro ganha");
    }

    @Test
    void contraOComputadorENaAnuladaNinguemGanhaNemPerde() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        String ia = Partidas.contraComputador(ana);
        assertEquals(200, ana.post("/api/v1/partidas/" + ia + "/abandono", null).status());
        assertEquals(1200, elo(ana, "damas"));

        String id = Partidas.damas(ana, beto);
        Cliente juiza = Cliente.jogadorComApelidoExato(arena.url(), arbitro);
        assertEquals(200, juiza.post("/api/v1/partidas/" + id + "/anulacao", null).status());
        assertEquals(1200, elo(ana, "damas"));
        assertEquals(1200, elo(beto, "damas"));
        assertEquals(null, linhaDo(ana, "damas"), "quem não jogou nada que conte não entra no ranking");
    }

    @Test
    void oRankingVemDoMaiorParaOMenorComPosicao() {
        Cliente a = Cliente.jogador(arena.url(), "a"), b = Cliente.jogador(arena.url(), "b"), c = Cliente.jogador(arena.url(), "c");
        vence(a, b, "xadrez");
        vence(a, c, "xadrez");
        vence(b, c, "xadrez");
        JsonNode r = Cliente.anonimo(arena.url()).get("/api/v1/ranking?jogo=xadrez").json();
        int ultima = Integer.MAX_VALUE, posicaoAnterior = 0;
        for (JsonNode l : r) {
            assertTrue(l.get("elo").asInt() <= ultima, "em ordem decrescente");
            assertEquals(posicaoAnterior + 1, l.get("posicao").asInt());
            ultima = l.get("elo").asInt();
            posicaoAnterior = l.get("posicao").asInt();
        }
        assertTrue(linhaDo(a, "xadrez").get("posicao").asInt() < linhaDo(b, "xadrez").get("posicao").asInt());
        assertTrue(linhaDo(b, "xadrez").get("posicao").asInt() < linhaDo(c, "xadrez").get("posicao").asInt());
        assertEquals(2, linhaDo(c, "xadrez").get("partidas").asInt());
    }

    @Test
    void rankingDeJogoQueNaoExisteE400() {
        Partidas.confereProblema(Cliente.anonimo(arena.url()).get("/api/v1/ranking?jogo=bisca"), 400);
        Partidas.confereProblema(Cliente.anonimo(arena.url()).get("/api/v1/ranking"), 400);
    }

    @Test
    void partidasQueAcabamJuntasContamTodas() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        List<Cliente> todos = new ArrayList<>(List.of(ana, beto));
        for (int i = 0; i < 6; i++) todos.add(Cliente.jogador(arena.url(), "visita"));
        List<Cliente> desistem = new ArrayList<>();
        List<String> abertas = new ArrayList<>();
        for (int i = 0; i < 20; i++) {                       // com o beto, trocando de lado e de vencedor
            abertas.add(i % 2 == 0 ? Partidas.damas(ana, beto) : Partidas.damas(beto, ana));
            desistem.add(i % 4 < 2 ? ana : beto);
        }
        for (int i = 0; i < 24; i++) {                       // com as visitas, a ana vence todas
            Cliente visita = todos.get(2 + i % 6);
            abertas.add(Partidas.damas(ana, visita));
            desistem.add(visita);
        }
        try (var fios = Executors.newFixedThreadPool(8)) {
            List<Future<Resposta>> fins = new ArrayList<>();
            for (int i = 0; i < abertas.size(); i++) {
                Cliente desiste = desistem.get(i);
                String caminho = "/api/v1/partidas/" + abertas.get(i) + "/abandono";
                fins.add(fios.submit(() -> desiste.post(caminho, null)));
            }
            for (var f : fins) assertEquals(200, f.get().status(), "o fim de uma partida falhou");
        }
        assertEquals(44, linhaDo(ana, "damas").get("partidas").asInt());
        assertEquals(20, linhaDo(beto, "damas").get("partidas").asInt());
        int soma = 0;
        for (Cliente c : todos) soma += elo(c, "damas");
        assertEquals(8 * 1200, soma, "alguma mudança se perdeu");
    }

    @Test
    void oEloContinuaDepoisDoReinicio() {
        String banco = "spring.datasource.url=jdbc:h2:mem:elo" + System.nanoTime()
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        Cliente carla, dani;
        try (var uma = Servidores.spring(banco)) {
            carla = Cliente.jogador(uma.url(), "carla");
            dani = Cliente.jogador(uma.url(), "dani");
            assertEquals(200, dani.post("/api/v1/partidas/" + Partidas.damas(carla, dani) + "/abandono", null).status());
        }
        try (var outra = Servidores.spring(banco)) {
            JsonNode elo = Cliente.anonimo(outra.url()).get("/api/v1/jogadores/" + carla.apelido()).json().get("elo");
            assertEquals(1216, elo.get("damas").asInt());
        }
    }

    @Test
    void noBaralhoSoContaAMesaDeDois() {
        List<Cliente> mesa = new ArrayList<>();
        for (String nome : List.of("ana", "dani", "carla", "davi")) mesa.add(Cliente.jogador(arena.url(), nome));
        String id = Partidas.abrir(mesa.get(0), "{\"jogo\":\"baralho\",\"variante\":\"truco\",\"adversarios\":[\""
                + mesa.get(1).apelido() + "\",\"" + mesa.get(2).apelido() + "\",\"" + mesa.get(3).apelido() + "\"]}");
        assertEquals(200, mesa.get(1).post("/api/v1/partidas/" + id + "/abandono", null).status());
        for (Cliente c : mesa) {
            assertEquals(1200, elo(c, "baralho"));
            assertEquals(null, linhaDo(c, "baralho"), "a mesa de quatro não conta nem como partida");
        }

        id = Partidas.abrir(mesa.get(0), "{\"jogo\":\"baralho\",\"variante\":\"poquer\",\"adversarios\":[\"" + mesa.get(1).apelido() + "\"]}");
        assertEquals(200, mesa.get(1).post("/api/v1/partidas/" + id + "/abandono", null).status());
        assertEquals(1216, elo(mesa.get(0), "baralho"));
        assertEquals(1184, elo(mesa.get(1), "baralho"));
    }

    static JsonNode linhaDo(Cliente c, String jogo) {
        for (JsonNode l : Cliente.anonimo(arena.url()).get("/api/v1/ranking?jogo=" + jogo).json())
            if (l.get("apelido").asString().equals(c.apelido())) return l;
        return null;
    }
}
