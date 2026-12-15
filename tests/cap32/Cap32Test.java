package cap32;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import apoio.Cliente;
import apoio.RelogioDeTeste;
import apoio.Resposta;
import apoio.Servidores;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 32, o projeto final: o torneio entre escolas. Três torneios no mesmo servidor, com os juízes de verdade:
 * damas no suíço, xadrez no eliminatório e escopa no suíço com folga. Cada conta joga sozinha, escolhendo ao
 * acaso entre os lances legais que a Arena manda, como faria um adaptador do livro 1, 2 ou 3. Partida que passa
 * do limite de lances termina com abandono de quem tem a vez. No fim, cada torneio tem campeão e a soma por escola.
 */
class Cap32Test {

    static final int LIMITE_DE_LANCES = 160;
    static final List<String> ESCOLAS = List.of("IFTM Paracatu", "Escola do Córrego Rico", "Colégio da Serra", "Escola Vereda");

    static Servidores.Ligado arena;
    static RelogioDeTeste relogio;
    static String nomeDaAdmin = "diretora_" + Long.toString(System.nanoTime() % 1_000_000, 36);
    static Cliente admin;
    static final Random SORTE = new Random(32);

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring(new Class<?>[] {RelogioDeTeste.Config.class}, "arena.admins=" + nomeDaAdmin);
        relogio = arena.bean(RelogioDeTeste.class);
        admin = Cliente.jogadorComApelidoExato(arena.url(), nomeDaAdmin);
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    // ------------------------------------------------------------------ montar o torneio

    static String criar(String jogo, String variante, String formato, Integer rodadas) {
        String corpo = "{\"nome\":\"Torneio entre escolas: " + jogo + "\",\"jogo\":\"" + jogo + "\""
                + (variante == null ? "" : ",\"variante\":\"" + variante + "\"")
                + ",\"formato\":\"" + formato + "\"" + (rodadas == null ? "" : ",\"rodadas\":" + rodadas)
                + ",\"inicio\":\"" + relogio.instant().plus(Duration.ofHours(1)) + "\"}";
        Resposta r = admin.post("/api/v1/torneios", corpo);
        assertEquals(201, r.status(), r::toString);
        return r.texto("id");
    }

    static void inscrever(String torneio, List<Cliente> quem) {
        for (Cliente c : quem) assertEquals(201, c.post("/api/v1/torneios/" + torneio + "/inscricoes", null).status());
    }

    static List<Cliente> delegacao(int porEscola, String prefixo, Map<String, Cliente> todos) {
        List<Cliente> r = new ArrayList<>();
        for (int i = 0; i < porEscola; i++)
            for (String escola : ESCOLAS) {
                Cliente c = Cliente.jogadorDaEscola(arena.url(), prefixo + i, escola);
                todos.put(c.apelido(), c);
                r.add(c);
            }
        return r;
    }

    // ------------------------------------------------------------------ jogar

    /** Joga a partida até o fim: cada um, na sua vez, escolhe um lance legal ao acaso. */
    static void jogarAteOFim(String id, Map<String, Cliente> todos) {
        Cliente qualquer = todos.values().iterator().next();
        for (int passos = 0; passos < 2000; passos++) {
            JsonNode p = qualquer.get("/api/v1/partidas/" + id).json();
            if (p.get("situacao").get("terminou").asBoolean()) return;
            int vez = p.get("estado").get("vez").asInt();
            Cliente daVez = todos.get(p.get("assentos").get(vez).get("apelido").asString());
            int numero = p.get("numero").asInt() + 1;
            if (numero > LIMITE_DE_LANCES) {
                assertEquals(200, daVez.post("/api/v1/partidas/" + id + "/abandono", null).status());
                return;
            }
            JsonNode legais = daVez.get("/api/v1/partidas/" + id + "/lances-legais").json();
            assertTrue(legais.size() > 0, "partida em andamento sem lance legal para a vez: " + p);
            JsonNode escolhido = legais.get(SORTE.nextInt(legais.size()));
            Resposta r = daVez.post("/api/v1/partidas/" + id + "/lances",
                    "{\"numero\":" + numero + ",\"lance\":" + escolhido + "}");
            assertEquals(201, r.status(), () -> "o lance legal " + escolhido + " foi recusado: " + r);
        }
        fail("a partida " + id + " não terminou");
    }

    static JsonNode detalhe(String torneio) {
        return Cliente.anonimo(arena.url()).get("/api/v1/torneios/" + torneio).json();
    }

    /** Joga todas as rodadas do torneio até ele encerrar e devolve quantas rodadas houve. */
    static int jogarOTorneio(String torneio, Map<String, Cliente> todos) {
        Set<String> jogadas = new HashSet<>();
        long fim = System.nanoTime() + Duration.ofMinutes(4).toNanos();
        while (System.nanoTime() < fim) {
            if ("encerrado".equals(detalhe(torneio).get("estado").asString()))
                return Cliente.anonimo(arena.url()).get("/api/v1/torneios/" + torneio + "/rodadas").json().size();
            boolean jogou = false;
            for (JsonNode rodada : Cliente.anonimo(arena.url()).get("/api/v1/torneios/" + torneio + "/rodadas").json())
                for (JsonNode p : rodada.get("partidas"))
                    if (jogadas.add(p.get("id").asString())) {
                        jogarAteOFim(p.get("id").asString(), todos);
                        jogou = true;
                    }
            if (!jogou) dormir();
        }
        fail("o torneio não encerrou: " + detalhe(torneio));
        return 0;
    }

    static void dormir() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    // ------------------------------------------------------------------ o torneio

    @Test
    void oTorneioEntreEscolasComDamasXadrezEEscopa() {
        Map<String, Cliente> todos = new LinkedHashMap<>();
        String damas = criar("damas", null, "suico", 3);
        String xadrez = criar("xadrez", null, "eliminatorio", null);
        String escopa = criar("baralho", "escopa", "suico", 2);
        inscrever(damas, delegacao(2, "dama", todos));          // 8 jogadores, 2 por escola
        List<Cliente> enxadristas = delegacao(1, "rei", todos);  // 4 escolas + 2 = 6: o eliminatório tem folgas
        enxadristas.add(Cliente.jogadorDaEscola(arena.url(), "rei", ESCOLAS.get(0)));
        enxadristas.add(Cliente.jogadorDaEscola(arena.url(), "rei", ESCOLAS.get(1)));
        enxadristas.subList(4, 6).forEach(c -> todos.put(c.apelido(), c));
        inscrever(xadrez, enxadristas);
        List<Cliente> cartas = delegacao(1, "carta", todos);
        Cliente avulso = Cliente.jogador(arena.url(), "avulso");   // sem escola: joga, mas não soma para ninguém
        todos.put(avulso.apelido(), avulso);
        cartas.add(avulso);
        inscrever(escopa, cartas);                               // 5 jogadores: uma folga por rodada

        relogio.avancar(Duration.ofHours(2));

        assertEquals(3, jogarOTorneio(damas, todos));
        assertEquals(3, jogarOTorneio(xadrez, todos), "6 inscritos: chave de 8, três rodadas");
        assertEquals(2, jogarOTorneio(escopa, todos));

        conferir(damas, 8, 3 * 4);
        conferir(xadrez, 6, -1);
        conferir(escopa, 5, 2 * 2 + 2);

        // cada partida de dois humanos mexeu no Elo; o ranking de cada jogo tem quem jogou
        for (String jogo : List.of("damas", "xadrez", "baralho"))
            assertTrue(Cliente.anonimo(arena.url()).get("/api/v1/ranking?jogo=" + jogo).json().size() > 0, jogo);
    }

    /** Campeão, classificação ordenada e soma por escola batendo com a soma dos jogadores. */
    static void conferir(String torneio, int inscritos, int pontosEsperados) {
        JsonNode d = detalhe(torneio);
        assertEquals("encerrado", d.get("estado").asString());
        assertNotNull(d.get("campeao"), "torneio encerrado tem campeão");
        JsonNode c = d.get("classificacao");
        assertEquals(inscritos, c.size());
        assertEquals(d.get("campeao").asString(), c.get(0).get("apelido").asString());
        double total = 0;
        Map<String, Double> porEscola = new HashMap<>();
        for (JsonNode l : c) {
            total += l.get("pontos").asDouble();
            if (l.hasNonNull("escola")) porEscola.merge(l.get("escola").asString(), l.get("pontos").asDouble(), Double::sum);
        }
        if (pontosEsperados >= 0) assertEquals(pontosEsperados, total, 1e-9, "cada partida e cada folga valem 1 ponto");
        JsonNode escolas = d.get("escolas");
        assertEquals(porEscola.size(), escolas.size(), "uma linha por escola, sem o jogador avulso");
        double anterior = Double.MAX_VALUE;
        for (JsonNode e : escolas) {
            double p = e.get("pontos").asDouble();
            assertEquals(porEscola.get(e.get("escola").asString()), p, 1e-9, "a soma da escola " + e.get("escola"));
            assertTrue(p <= anterior, "as escolas vêm da maior soma para a menor");
            anterior = p;
        }
        assertTrue(ESCOLAS.containsAll(porEscola.keySet()));
    }
}
