package cap24;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 24: três jogos num servidor só, e o baralho com cartas escondidas. O juiz de baralho do
 * lib/motores-referencia.jar entra pelo mesmo ServiceLoader dos outros dois. Cada conta vê a própria mão,
 * quantas cartas os outros têm e a mesa; quem só assiste não vê mão nenhuma.
 */
class Cap24Test {

    static Servidores.Ligado arena;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring();
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static List<Cliente> contas(String... nomes) {
        List<Cliente> r = new ArrayList<>();
        for (String n : nomes) r.add(Cliente.jogador(arena.url(), n));
        return r;
    }

    static String baralho(Cliente quem, String variante, List<Cliente> adversarios) {
        StringBuilder a = new StringBuilder();
        for (Cliente c : adversarios) a.append(a.isEmpty() ? "" : ",").append('"').append(c.apelido()).append('"');
        return Partidas.abrir(quem, "{\"jogo\":\"baralho\",\"variante\":\"" + variante + "\",\"adversarios\":[" + a + "]}");
    }

    static JsonNode estado(Cliente c, String id) {
        return c.get("/api/v1/partidas/" + id).json().get("estado");
    }

    static Set<String> cartas(JsonNode lista) {
        Set<String> r = new HashSet<>();
        if (lista != null) for (JsonNode c : lista) if (!c.isNull()) r.add(c.toString());
        return r;
    }

    @Test
    void osTresJogosNoMesmoServidor() {
        List<Cliente> c = contas("ana", "beto");
        Partidas.damas(c.get(0), c.get(1));
        Partidas.xadrez(c.get(0), c.get(1));
        String id = baralho(c.get(0), "poquer", List.of(c.get(1)));
        JsonNode p = c.get(0).get("/api/v1/partidas/" + id).json();
        assertEquals("baralho", p.get("jogo").asString());
        assertEquals("poquer", p.get("variante").asString());
        assertEquals("baralho", p.get("estado").get("jogo").asString());
        assertEquals(2, p.get("estado").get("mao").size(), "no pôquer cada um começa com duas cartas");
    }

    @Test
    void trucoComQuatroContasCadaUmVeSoAPropriaMao() {
        List<Cliente> c = contas("ana", "beto", "carla", "davi");
        String id = baralho(c.get(0), "truco", c.subList(1, 4));
        List<Set<String>> maos = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            JsonNode e = estado(c.get(i), id);
            assertEquals(i, e.get("jogador").asInt(), "o estado diz quem está olhando");
            assertEquals(3, e.get("mao").size(), "no truco cada um recebe três cartas");
            JsonNode outros = e.get("cartasDosOutros");
            assertEquals(3, outros.size(), "os outros três aparecem só com a contagem");
            assertFalse(outros.has(String.valueOf(i)), "a própria mão não entra em cartasDosOutros");
            for (var x : outros.properties()) assertEquals(3, x.getValue().asInt());
            maos.add(cartas(e.get("mao")));
        }
        for (int i = 0; i < 4; i++) {
            String visto = estado(c.get(i), id).toString();
            for (int j = 0; j < 4; j++) {
                if (i == j) continue;
                for (String carta : maos.get(j))
                    assertFalse(visto.contains(carta) && !maos.get(i).contains(carta) && !mesa(estado(c.get(i), id)).contains(carta),
                            "a conta " + i + " vê uma carta da mão da conta " + j);
            }
        }
    }

    static Set<String> mesa(JsonNode e) {
        Set<String> r = new HashSet<>();
        for (var m : e.get("mesa").properties()) r.addAll(cartas(m.getValue()));
        return r;
    }

    @Test
    void quemSoAssisteNaoVeMaoNenhuma() {
        List<Cliente> c = contas("ana", "beto", "carla");
        String id = baralho(c.get(0), "poquer", List.of(c.get(1)));
        JsonNode e = estado(c.get(2), id);
        assertEquals(0, e.get("mao").size(), "quem não joga a partida não vê mão");
        assertEquals(2, e.get("cartasDosOutros").size(), "mas vê quantas cartas cada assento tem");
        JsonNode p = c.get(2).get("/api/v1/partidas/" + id).json();
        assertTrue(p.get("meuAssento") == null || p.get("meuAssento").isNull());
    }

    @Test
    void quemTemAVezJogaUmaJogadaLegal() {
        List<Cliente> c = contas("ana", "beto");
        String id = baralho(c.get(0), "poquer", List.of(c.get(1)));
        int vez = estado(c.get(0), id).get("vez").asInt();
        Cliente daVez = c.get(vez), outro = c.get(1 - vez);
        JsonNode legais = daVez.get("/api/v1/partidas/" + id + "/lances-legais").json();
        assertTrue(legais.size() >= 2, "no pôquer há pelo menos correr e pagar ou passar");
        assertEquals(0, outro.get("/api/v1/partidas/" + id + "/lances-legais").json().size(), "fora da vez, lista vazia");
        JsonNode escolhida = null;
        for (JsonNode l : legais) if (!l.get("tipo").asString().equals("correr")) escolhida = l;
        Resposta r = daVez.post("/api/v1/partidas/" + id + "/lances",
                "{\"numero\":1,\"lance\":{\"jogo\":\"baralho\",\"tipo\":\"" + escolhida.get("tipo").asString() + "\""
                        + (escolhida.has("valor") ? ",\"valor\":" + escolhida.get("valor").asLong() : "") + "}}");
        assertEquals(201, r.status(), r::toString);
        assertEquals(escolhida.get("texto").asString(), r.json().get("lance").get("lance").get("texto").asString(),
                "o servidor devolve a jogada com o texto do livro 3");
    }

    @Test
    void jogadaIlegalVolta422ComAsLegais() {
        List<Cliente> c = contas("ana", "beto", "carla", "davi");
        String id = baralho(c.get(0), "truco", c.subList(1, 4));
        int vez = estado(c.get(0), id).get("vez").asInt();
        Cliente daVez = c.get(vez);
        Set<String> minhas = cartas(estado(daVez, id).get("mao"));
        String fora = null;
        for (String naipe : List.of("paus", "copas", "espadas", "ouros"))
            for (int v = 1; v <= 13 && fora == null; v++) {
                String carta = "{\"valor\":" + v + ",\"naipe\":\"" + naipe + "\"}";
                if (!minhas.contains(carta)) fora = carta;
            }
        Resposta r = daVez.post("/api/v1/partidas/" + id + "/lances",
                "{\"numero\":1,\"lance\":{\"jogo\":\"baralho\",\"tipo\":\"jogar\",\"cartas\":[" + fora + "]}}");
        Partidas.confereProblema(r, 422);
        assertTrue(r.corpo().contains("lancesLegais") || r.corpo().contains("legais"), "o 422 traz as jogadas legais: " + r);
    }

    @Test
    void mesaComJogadoresDeMaisOuDeMenos() {
        List<Cliente> c = contas("ana", "beto", "carla");
        Partidas.confereProblema(c.get(0).post("/api/v1/partidas", "{\"jogo\":\"baralho\",\"variante\":\"truco\",\"adversarios\":[\""
                + c.get(1).apelido() + "\",\"" + c.get(2).apelido() + "\"]}"), 422);
        Partidas.confereProblema(c.get(0).post("/api/v1/partidas", "{\"jogo\":\"baralho\",\"variante\":\"bisca\",\"adversarios\":[\""
                + c.get(1).apelido() + "\"]}"), 422);
        Partidas.confereProblema(c.get(0).post("/api/v1/partidas", "{\"jogo\":\"baralho\",\"variante\":\"poquer\",\"regra\":\"nao-existe\","
                + "\"adversarios\":[\"" + c.get(1).apelido() + "\"]}"), 422);
        Partidas.confereProblema(c.get(0).post("/api/v1/partidas", "{\"jogo\":\"baralho\",\"adversarios\":[\""
                + c.get(1).apelido() + "\"]}"), 400);
    }

    @Test
    void pacienciaSozinhoComOsMontesPorExtenso() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.abrir(ana, "{\"jogo\":\"baralho\",\"variante\":\"paciencia\"}");
        JsonNode p = ana.get("/api/v1/partidas/" + id).json();
        assertEquals(1, p.get("assentos").size(), "a paciência é de um jogador só");
        JsonNode mesa = p.get("estado").get("mesa");
        assertTrue(mesa.has("fundacao-copas"), "os montes com naipe vão por extenso: " + mesa.propertyNames());
        assertTrue(mesa.has("coluna-7"));
        assertEquals(7, mesa.get("coluna-7").size());
        assertTrue(mesa.get("coluna-7").get(0).isNull(), "carta virada vem como null");
    }

    @Test
    void trucoContraOComputadorCompletaAMesa() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.abrir(ana, "{\"jogo\":\"baralho\",\"variante\":\"truco\"}");
        JsonNode p = ana.get("/api/v1/partidas/" + id).json();
        assertEquals(4, p.get("assentos").size());
        int ias = 0;
        for (JsonNode a : p.get("assentos")) if (a.has("ia") && a.get("ia").asBoolean()) ias++;
        assertEquals(3, ias, "três assentos do computador");
        assertEquals(0, p.get("estado").get("vez").asInt(), "o computador joga até a vez voltar para a ana");
    }

    @Test
    void noTrucoQuemAbandonaEntregaParaAOutraDupla() {
        List<Cliente> c = contas("ana", "beto", "carla", "davi");
        String id = baralho(c.get(0), "truco", c.subList(1, 4));
        assertEquals(200, c.get(1).post("/api/v1/partidas/" + id + "/abandono", null).status());
        JsonNode s = c.get(0).get("/api/v1/partidas/" + id).json().get("situacao");
        assertEquals("abandono", s.get("motivo").asString());
        assertEquals("[0,2]", s.get("vencedores").toString(), "beto (1) e davi (3) são uma dupla; ana (0) e carla (2) vencem");
    }

    // ------------------------------------------------------------------ o que é de todos e o que é de cada um

    /** Joga a primeira jogada legal que põe carta na mesa. */
    static JsonNode jogaUmaCarta(Cliente quem, String id, int numero) {
        for (JsonNode l : quem.get("/api/v1/partidas/" + id + "/lances-legais").json())
            if (l.get("tipo").asString().equals("jogar")) {
                Resposta r = quem.post("/api/v1/partidas/" + id + "/lances", "{\"numero\":" + numero + ",\"lance\":" + l + "}");
                assertEquals(201, r.status(), r::toString);
                return r.json();
            }
        throw new AssertionError("ninguém devia ficar sem carta para jogar na primeira vaza");
    }

    @Test
    void osEventosNaoMostramAMaoDeNinguem() {
        List<Cliente> c = contas("ana", "beto", "carla", "davi", "elisa");
        String id = baralho(c.get(0), "truco", c.subList(1, 4));
        for (int n = 1; n <= 3; n++) jogaUmaCarta(c.get(estado(c.get(0), id).get("vez").asInt()), id, n);
        Set<String> escondidas = new HashSet<>();
        for (int i = 0; i < 4; i++) escondidas.addAll(cartas(estado(c.get(i), id).get("mao")));
        assertEquals(9, escondidas.size(), "três cartas jogadas, nove ainda nas mãos");
        for (String caminho : List.of("/eventos?depois=0", "/lances")) {
            String publico = c.get(4).get("/api/v1/partidas/" + id + caminho).corpo();
            for (String carta : escondidas)
                assertFalse(publico.contains(carta), caminho + " mostra a quem assiste uma carta que está na mão: " + carta);
        }
    }

    @Test
    void aSementeNaoSaiDaArena() {
        List<Cliente> c = contas("ana", "beto");
        String id = baralho(c.get(0), "poquer", List.of(c.get(1)));
        for (String caminho : List.of("/" + id, "/" + id + "/eventos?depois=0", "?jogo=baralho"))
            assertFalse(c.get(0).get("/api/v1/partidas" + caminho).corpo().contains("semente"),
                    "com a semente, qualquer um refaz o baralho: " + caminho);
    }

    @Test
    void umaContaChamadaComputadorNaoSentaNoLugarDele() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.abrir(ana, "{\"jogo\":\"baralho\",\"variante\":\"truco\"}");
        String nome = ana.get("/api/v1/partidas/" + id).json().get("assentos").get(1).get("apelido").asString();
        Cliente intruso = Cliente.jogadorComApelidoExato(arena.url(), nome);
        assertEquals(0, estado(intruso, id).get("mao").size(), "ele vê a mão do computador");
        int status = intruso.post("/api/v1/partidas/" + id + "/abandono", null).status();
        assertTrue(status == 401 || status == 403, "sem conta com esse nome (401) ou fora da mesa (403): " + status);
    }

    // ------------------------------------------------------------------ a mesa que o juiz aceita

    @ParameterizedTest
    @CsvSource({"truco,paulista", "poquer,limite-fixo"})
    void aRegraEscolhidaValeEAparece(String variante, String regra) {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Resposta r = ana.post("/api/v1/partidas",
                "{\"jogo\":\"baralho\",\"variante\":\"" + variante + "\",\"regra\":\"" + regra + "\"}");
        assertEquals(201, r.status(), r::toString);
        assertEquals(regra, r.texto("regra"));
        assertEquals(variante, r.texto("variante"));
    }

    @ParameterizedTest
    @CsvSource({"vinte-e-um,1", "paciencia,1", "burro,3", "cacheta,2", "escopa,2", "buraco,4", "truco,4", "poquer,2"})
    void sozinhoContraOComputadorAMesaTemOMinimoDeGente(String variante, int lugares) {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.abrir(ana, "{\"jogo\":\"baralho\",\"variante\":\"" + variante + "\"}");
        JsonNode p = ana.get("/api/v1/partidas/" + id).json();
        assertEquals(lugares, p.get("assentos").size());
        assertTrue(p.get("situacao").get("terminou").asBoolean() || p.get("estado").get("vez").asInt() == 0,
                "a vez devia ser da ana");
    }

    @Test
    void damasEXadrezContinuamParaDois() {
        List<Cliente> c = contas("ana", "beto", "carla");
        for (String jogo : List.of("damas", "xadrez"))
            Partidas.confereProblema(c.get(0).post("/api/v1/partidas", "{\"jogo\":\"" + jogo + "\",\"adversarios\":[\""
                    + c.get(1).apelido() + "\",\"" + c.get(2).apelido() + "\"]}"), 422);
    }

    // ------------------------------------------------------------------ o computador joga

    @Test
    void oComputadorRespondeNasDamas() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        assertEquals(201, Partidas.damas(ana, id, 1, "23-19").status());
        JsonNode eventos = ana.get("/api/v1/partidas/" + id + "/eventos?depois=1").json();
        assertEquals(1, eventos.size(), "a resposta do computador é um evento como os outros");
        assertEquals(1, eventos.get(0).get("lance").get("assento").asInt());
        assertEquals(2, eventos.get(0).get("lance").get("numero").asInt());
    }

    /** Joga o que vier até o fim; a partida de truco sempre acaba. */
    static JsonNode ateOFim(Cliente quem, String id) {
        for (int i = 0; i < 2000; i++) {
            JsonNode p = quem.get("/api/v1/partidas/" + id).json();
            if (p.get("situacao").get("terminou").asBoolean()) return p;
            JsonNode legais = quem.get("/api/v1/partidas/" + id + "/lances-legais").json();
            JsonNode l = legais.get(i % legais.size());
            Resposta r = quem.post("/api/v1/partidas/" + id + "/lances",
                    "{\"numero\":" + (p.get("numero").asInt() + 1) + ",\"lance\":" + l + "}");
            assertEquals(201, r.status(), r::toString);
        }
        throw new AssertionError("dois mil lances, e o truco não acabou");
    }

    @Test
    void oTrucoContraOComputadorVaiAteOFim() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.abrir(ana, "{\"jogo\":\"baralho\",\"variante\":\"truco\"}");
        JsonNode s = ateOFim(ana, id).get("situacao");
        assertEquals("regras", s.get("motivo").asString());
        assertTrue(Set.of("[0,2]", "[1,3]").contains(s.get("vencedores").toString()), "vence uma dupla: " + s);
        assertEquals(2, s.get("placar").size(), "no truco, os pontos são da dupla");
    }

    @Test
    void oReinicioNaoMudaOQueOComputadorJogou() {
        String banco = "spring.datasource.url=jdbc:h2:mem:c" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        String id;
        Cliente ana;
        JsonNode antes;
        try (var primeira = Servidores.spring(banco)) {
            ana = Cliente.jogador(primeira.url(), "ana");
            id = Partidas.abrir(ana, "{\"jogo\":\"baralho\",\"variante\":\"poquer\"}");
            for (int i = 0; i < 5; i++) {
                JsonNode p = ana.get("/api/v1/partidas/" + id).json();
                if (p.get("situacao").get("terminou").asBoolean()) break;
                JsonNode l = ana.get("/api/v1/partidas/" + id + "/lances-legais").json().get(1);
                ana.post("/api/v1/partidas/" + id + "/lances",
                        "{\"numero\":" + (p.get("numero").asInt() + 1) + ",\"lance\":" + l + "}");
            }
            antes = ana.get("/api/v1/partidas/" + id).json();
        }
        try (var segunda = Servidores.spring(banco)) {
            Cliente deNovo = Cliente.deNovo(segunda.url(), ana);
            assertEquals(antes.get("estado"), deNovo.get("/api/v1/partidas/" + id).json().get("estado"));
        }
    }

    @Test
    void aDuplaVencedoraEAMesmaNaListaEDepoisDoReinicio() {
        String banco = "spring.datasource.url=jdbc:h2:mem:v" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        String id;
        Cliente ana;
        try (var primeira = Servidores.spring(banco)) {
            ana = Cliente.jogador(primeira.url(), "ana");
            id = Partidas.abrir(ana, "{\"jogo\":\"baralho\",\"variante\":\"truco\"}");
            assertEquals(200, ana.post("/api/v1/partidas/" + id + "/abandono", null).status());
            JsonNode daLista = ana.get("/api/v1/partidas?jogo=baralho").json().get(0);
            assertEquals("[1,3]", daLista.get("situacao").get("vencedores").toString(),
                    "a ana (0) desistiu, e o computador 2, a dupla dela, perdeu junto");
        }
        try (var segunda = Servidores.spring(banco)) {
            JsonNode p = Cliente.deNovo(segunda.url(), ana).get("/api/v1/partidas/" + id).json();
            assertEquals("[1,3]", p.get("situacao").get("vencedores").toString());
        }
    }

    // ------------------------------------------------------------------ a fila e o baralho

    @Test
    void aFilaJuntaQuemPediuAMesmaVariante() {
        List<Cliente> c = contas("ana", "beto", "carla");
        String poquer = "{\"jogo\":\"baralho\",\"variante\":\"poquer\"}";
        assertEquals(202, c.get(0).post("/api/v1/fila", poquer).status());
        assertEquals(202, c.get(1).post("/api/v1/fila", "{\"jogo\":\"baralho\",\"variante\":\"escopa\"}").status());
        assertEquals(202, c.get(2).post("/api/v1/fila", poquer).status());
        String id = null;
        for (int i = 0; i < 10 && id == null; i++) {
            JsonNode avisos = c.get(0).get("/api/v1/fila/eventos?depois=0").json();
            if (avisos.size() > 0) id = avisos.get(0).get("partida").asString();
        }
        JsonNode p = c.get(2).get("/api/v1/partidas/" + id).json();
        assertEquals("poquer", p.get("variante").asString());
        assertEquals(1, p.get("meuAssento").asInt());
        c.get(1).delete("/api/v1/fila");
    }

    @Test
    void aFilaRecusaOQueNaoCabeEmDois() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Partidas.confereProblema(ana.post("/api/v1/fila", "{\"jogo\":\"baralho\",\"variante\":\"truco\"}"), 422);
        Partidas.confereProblema(ana.post("/api/v1/fila", "{\"jogo\":\"baralho\",\"variante\":\"bisca\"}"), 422);
        Partidas.confereProblema(ana.post("/api/v1/fila", "{\"jogo\":\"baralho\"}"), 400);
    }
}
