package cap32;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 *
 * Os outros testes olham só a soma: o nome digitado de vários jeitos, quem não disse a escola, o empate e a Arena que
 * cai no meio do torneio.
 */
class Cap32Test {

    static final int LIMITE_DE_LANCES = 160;
    static final List<String> ESCOLAS = List.of("Instituto Buriti Dourado", "Escola Vizinha", "Escola Rio Bom", "Escola Sertão das Veredas");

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

    // ------------------------------------------------------------------ a soma por escola

    static Cliente aluno(String escola) {
        return Cliente.jogadorDaEscola(arena.url(), "aluno", escola);
    }

    /** As escolas de um torneio que ainda não começou, com estas pessoas inscritas. */
    static JsonNode escolasDe(Cliente... quem) {
        String t = criar("damas", null, "suico", 2);
        inscrever(t, List.of(quem));
        return detalhe(t).get("escolas");
    }

    static List<String> nomes(JsonNode escolas) {
        List<String> r = new ArrayList<>();
        for (JsonNode e : escolas) r.add(e.get("escola").asString());
        return r;
    }

    @Test
    void oMesmoNomeDigitadoDeVariosJeitosEUmaEscolaSo() {
        JsonNode e = escolasDe(aluno("Escola da Estação"), aluno("escola da estação"), aluno("ESCOLA DA ESTAÇÃO"),
                aluno("Escola da Estacao"), aluno("  Escola  da Estação "));
        assertEquals(1, e.size(), () -> "é uma escola só: " + e);
        assertEquals(5, e.get(0).get("jogadores").asInt());
    }

    @Test
    void noTelaoVaiAGrafiaQueMaisGenteUsou() {
        assertEquals(List.of("Escola da Estação"),
                nomes(escolasDe(aluno("ESCOLA DA ESTACAO"), aluno("Escola da Estação"), aluno("escola da estacao"),
                        aluno("Escola da Estação"))));
    }

    @Test
    void escolasDeNomesParecidosNaoSeJuntam() {
        JsonNode e = escolasDe(aluno("Escola 1"), aluno("Escola 2"), aluno("Escola 12"));
        assertEquals(Set.of("Escola 1", "Escola 2", "Escola 12"), new HashSet<>(nomes(e)));
    }

    @Test
    void quemNaoDisseAEscolaFicaForaDaSomaEContinuaNaClassificacao() {
        String t = criar("damas", null, "suico", 2);
        inscrever(t, List.of(Cliente.jogador(arena.url(), "porteiro"), aluno(""), aluno("   "), aluno("Escola 1")));
        JsonNode d = detalhe(t);
        assertEquals(4, d.get("classificacao").size());
        for (JsonNode c : d.get("classificacao"))
            if (c.get("apelido").asString().startsWith("porteiro"))
                assertFalse(c.has("escola"), () -> "quem não disse a escola aparece sem o campo: " + c);
        assertEquals(List.of("Escola 1"), nomes(d.get("escolas")));
        assertEquals(1, d.get("escolas").get(0).get("jogadores").asInt());
    }

    @Test
    void noEmpateVemAntesQuemTrouxeMenosGente() {
        JsonNode e = escolasDe(aluno("Escola 1"), aluno("Escola 1"), aluno("Escola 2"));
        assertEquals(List.of("Escola 2", "Escola 1"), nomes(e));
        assertEquals(1, e.get(0).get("posicao").asInt());
        assertEquals(2, e.get(1).get("posicao").asInt());
    }

    @Test
    void empateNosPontosENaGenteDivideAPosicao() {
        JsonNode e = escolasDe(aluno("Escola 1"), aluno("Escola 2"), aluno("Escola 3"), aluno("Escola 3"));
        List<Integer> posicoes = new ArrayList<>();
        for (JsonNode x : e) posicoes.add(x.get("posicao").asInt());
        assertEquals(List.of(1, 1, 3), posicoes, "duas em primeiro, nenhuma em segundo");
    }

    @Test
    void torneioSemEscolaNenhumaTemAListaVazia() {
        assertEquals(0, escolasDe(Cliente.jogador(arena.url(), "avulsa"), Cliente.jogador(arena.url(), "avulso")).size());
    }

    /** A Arena cai com a segunda rodada em andamento. Quando volta, a soma é a mesma, e o torneio chega ao fim. */
    @Test
    void aArenaCaiNoMeioDoTorneioEASomaContinua() {
        String banco = "spring.datasource.url=jdbc:h2:mem:queda" + System.nanoTime()
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        String papel = "arena.admins=" + nomeDaAdmin;
        String t;
        JsonNode antes;
        Class<?>[] comRelogio = {RelogioDeTeste.Config.class};
        try (Servidores.Ligado uma = Servidores.spring(comRelogio, banco, papel)) {
            Cliente dona = Cliente.jogadorComApelidoExato(uma.url(), nomeDaAdmin);
            Resposta r = dona.post("/api/v1/torneios", "{\"nome\":\"queda\",\"jogo\":\"damas\",\"formato\":\"suico\","
                    + "\"rodadas\":2,\"inicio\":\"" + java.time.Instant.now().plus(Duration.ofHours(1)) + "\"}");
            assertEquals(201, r.status(), r::toString);
            t = r.texto("id");
            for (int i = 0; i < 4; i++) {
                String escola = i % 2 == 0 ? "Escola 1" : "escola 2";
                Cliente c = Cliente.jogadorDaEscola(uma.url(), "q" + i, escola);
                assertEquals(201, c.post("/api/v1/torneios/" + t + "/inscricoes", null).status());
            }
            uma.bean(RelogioDeTeste.class).avancar(Duration.ofHours(2));
            for (JsonNode mesa : esperarMesas(uma.url(), t, 1)) abandonar(uma.url(), mesa);
            esperarMesas(uma.url(), t, 2);
            antes = Cliente.anonimo(uma.url()).get("/api/v1/torneios/" + t).json();
            assertEquals(2.0, soma(antes.get("escolas")), 1e-9, "a primeira rodada distribuiu dois pontos");
        }
        try (Servidores.Ligado outra = Servidores.spring(comRelogio, banco, papel)) {
            outra.bean(RelogioDeTeste.class).avancar(Duration.ofHours(2));
            String url = outra.url();
            assertEquals(antes.get("escolas"), Cliente.anonimo(url).get("/api/v1/torneios/" + t).json().get("escolas"),
                    "a soma de antes da queda");
            for (JsonNode mesa : esperarMesas(url, t, 2)) abandonar(url, mesa);
            JsonNode d = null;
            for (int i = 0; i < 100; i++) {
                d = Cliente.anonimo(url).get("/api/v1/torneios/" + t).json();
                if ("encerrado".equals(d.get("estado").asString())) break;
                dormir();
            }
            assertEquals("encerrado", d.get("estado").asString(), "depois da queda, o torneio chega ao fim");
            assertEquals(4.0, soma(d.get("escolas")), 1e-9);
        }
    }

    static JsonNode esperarMesas(String url, String torneio, int rodada) {
        for (int i = 0; i < 200; i++) {
            JsonNode r = Cliente.anonimo(url).get("/api/v1/torneios/" + torneio + "/rodadas").json();
            if (r.size() >= rodada) return r.get(rodada - 1).get("partidas");
            dormir();
        }
        return fail("a rodada " + rodada + " não saiu");
    }

    /** Quem está no assento 0 abandona, se a partida ainda corre. */
    static void abandonar(String url, JsonNode mesa) {
        String id = mesa.get("id").asString();
        JsonNode p = Cliente.anonimo(url).get("/api/v1/partidas/" + id).json();
        if (p.get("situacao").get("terminou").asBoolean()) return;
        Cliente c = Cliente.jogadorComApelidoExato(url, p.get("assentos").get(0).get("apelido").asString());
        Resposta r = c.post("/api/v1/partidas/" + id + "/abandono", null);
        assertEquals(200, r.status(), r::toString);
    }

    static double soma(JsonNode escolas) {
        double s = 0;
        for (JsonNode e : escolas) s += e.get("pontos").asDouble();
        return s;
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
