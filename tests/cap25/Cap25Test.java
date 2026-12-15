package cap25;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 25: o Elo. Todo mundo começa com 1200 em cada jogo; K = 32; o resultado arredonda para o inteiro mais
 * perto. Só contam partidas entre duas contas: contra o computador ou anulada pelo árbitro, ninguém ganha nem perde.
 * Aqui as partidas terminam por abandono (quem abandona perde) e por empate combinado.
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

    static void empatam(Cliente a, Cliente b) {
        String id = Partidas.damas(a, b);
        assertEquals(200, a.post("/api/v1/partidas/" + id + "/empate", null).status());
        Resposta r = b.post("/api/v1/partidas/" + id + "/empate", null);
        assertEquals(200, r.status(), r::toString);
        assertEquals("acordo", a.get("/api/v1/partidas/" + id).json().get("situacao").get("motivo").asString());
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
        assertEquals(1200, elo(ana, "damas"));
        assertEquals(1200, elo(beto, "damas"));
        JsonNode linha = linhaDo(ana, "damas");
        assertEquals(1, linha.get("partidas").asInt(), "mas a partida conta");
    }

    @Test
    void empateComOMaisFortePuxaOsDoisParaOMeio() {
        Cliente forte = Cliente.jogador(arena.url(), "forte"), fraco = Cliente.jogador(arena.url(), "fraco");
        vence(forte, Cliente.jogador(arena.url(), "x"), "damas");
        vence(forte, Cliente.jogador(arena.url(), "y"), "damas");
        int antes = elo(forte, "damas");
        empatam(forte, fraco);
        assertTrue(elo(forte, "damas") < antes);
        assertTrue(elo(fraco, "damas") > 1200);
        assertEquals(antes + 1200, elo(forte, "damas") + elo(fraco, "damas"), "o que um perde o outro ganha");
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

    static JsonNode linhaDo(Cliente c, String jogo) {
        for (JsonNode l : Cliente.anonimo(arena.url()).get("/api/v1/ranking?jogo=" + jogo).json())
            if (l.get("apelido").asString().equals(c.apelido())) return l;
        return null;
    }
}
