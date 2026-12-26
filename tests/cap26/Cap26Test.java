package cap26;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import apoio.Cliente;
import apoio.Partidas;
import apoio.RelogioDeTeste;
import apoio.Resposta;
import apoio.Servidores;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 26: torneios. Quem é admin vem de arena.admins. O admin cria o torneio com a hora de início; os jogadores
 * se inscrevem antes dela; quando o relógio da Arena passa do início, ela emparelha a primeira rodada sozinha, e
 * cada rodada nova sai quando todas as partidas da anterior acabam. Vitória vale 1, empate meio, folga 1.
 * Aqui as partidas acabam por abandono (quem abandona perde), pelo tempo ou por um afogamento no xadrez.
 */
class Cap26Test {

    static Servidores.Ligado arena;
    static RelogioDeTeste relogio;
    static String nomeDaAdmin = "diretora_" + Long.toString(System.nanoTime() % 1_000_000, 36);
    static Cliente admin;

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

    // ------------------------------------------------------------------ ajudantes

    static String daquiAUmaHora() {
        return relogio.instant().plus(Duration.ofHours(1)).toString();
    }

    static String criar(String jogo, String variante, String formato, Integer rodadas) {
        String corpo = "{\"nome\":\"Copa do Córrego Rico\",\"jogo\":\"" + jogo + "\""
                + (variante == null ? "" : ",\"variante\":\"" + variante + "\"")
                + ",\"formato\":\"" + formato + "\"" + (rodadas == null ? "" : ",\"rodadas\":" + rodadas)
                + ",\"inicio\":\"" + daquiAUmaHora() + "\"}";
        Resposta r = admin.post("/api/v1/torneios", corpo);
        assertEquals(201, r.status(), r::toString);
        return r.texto("id");
    }

    static Map<String, Cliente> inscrever(String torneio, int quantos) {
        Map<String, Cliente> r = new LinkedHashMap<>();
        for (int i = 0; i < quantos; i++) {
            Cliente c = Cliente.jogador(arena.url(), "j" + i);
            Resposta ok = c.post("/api/v1/torneios/" + torneio + "/inscricoes", null);
            assertEquals(201, ok.status(), ok::toString);
            r.put(c.apelido(), c);
        }
        return r;
    }

    static JsonNode detalhe(String torneio) {
        return Cliente.anonimo(arena.url()).get("/api/v1/torneios/" + torneio).json();
    }

    static JsonNode rodadas(String torneio) {
        return Cliente.anonimo(arena.url()).get("/api/v1/torneios/" + torneio + "/rodadas").json();
    }

    /** Espera a rodada n aparecer (a Arena olha a cada 250 ms). */
    static JsonNode esperarRodada(String torneio, int n) {
        long fim = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < fim) {
            JsonNode r = rodadas(torneio);
            if (r.size() >= n) return r.get(n - 1);
            dormir();
        }
        fail("a rodada " + n + " não saiu; o torneio está " + detalhe(torneio));
        return null;
    }

    static void esperarEstado(String torneio, String estado) {
        long fim = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < fim) {
            if (estado.equals(detalhe(torneio).get("estado").asString())) return;
            dormir();
        }
        fail("o torneio não ficou " + estado + ": " + detalhe(torneio));
    }

    static void dormir() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    static String apelido(JsonNode partida, int assento) {
        return partida.get("assentos").get(assento).get("apelido").asString();
    }

    /** O assento dado abandona, e o outro vence. */
    static void abandona(Map<String, Cliente> todos, JsonNode partida, int assento) {
        Cliente quem = todos.get(apelido(partida, assento));
        Resposta r = quem.post("/api/v1/partidas/" + partida.get("id").asString() + "/abandono", null);
        assertEquals(200, r.status(), r::toString);
    }

    static void empatam(Map<String, Cliente> todos, JsonNode partida) {
        Partidas.empatar(todos.get(apelido(partida, 0)), todos.get(apelido(partida, 1)), partida.get("id").asString());
    }

    static void comecar(String torneio) {
        relogio.avancar(Duration.ofHours(2));
        esperarRodada(torneio, 1);
    }

    // ------------------------------------------------------------------ suíço

    @Test
    void quarentaInscritosFecham6RodadasSemNinguemRepetirAdversario() {
        String t = criar("xadrez", null, "suico", 6);
        Map<String, Cliente> todos = inscrever(t, 40);
        comecar(t);
        Set<String> pares = new HashSet<>();
        for (int n = 1; n <= 6; n++) {
            JsonNode rodada = esperarRodada(t, n);
            assertEquals(n, rodada.get("numero").asInt());
            assertEquals(20, rodada.get("partidas").size(), "40 jogadores, 20 mesas");
            assertEquals(0, rodada.get("folgas").size());
            Set<String> nestaRodada = new HashSet<>();
            int mesa = 0;
            for (JsonNode p : rodada.get("partidas")) {
                String a = apelido(p, 0), b = apelido(p, 1);
                assertTrue(nestaRodada.add(a) && nestaRodada.add(b), "ninguém joga duas vezes na mesma rodada");
                String par = a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
                assertTrue(pares.add(par), "rodada " + n + ": " + par + " já tinham jogado");
                // resultados variados: brancas vencem, pretas vencem e empate
                switch (mesa++ % 3) {
                    case 0 -> abandona(todos, p, 1);
                    case 1 -> abandona(todos, p, 0);
                    default -> empatam(todos, p);
                }
            }
        }
        esperarEstado(t, "encerrado");
        JsonNode d = detalhe(t);
        assertEquals(6, rodadas(t).size(), "nenhuma rodada a mais");
        JsonNode c = d.get("classificacao");
        assertEquals(40, c.size());
        double soma = 0, anterior = Double.MAX_VALUE;
        for (JsonNode l : c) {
            double p = l.get("pontos").asDouble();
            assertTrue(p <= anterior, "a classificação vem do mais pontuado ao menos");
            anterior = p;
            soma += p;
        }
        assertEquals(120.0, soma, 1e-9, "cada uma das 120 partidas distribui exatamente 1 ponto");
        assertEquals(c.get(0).get("apelido").asString(), d.get("campeao").asString());
    }

    @Test
    void comNumeroImparCadaRodadaTemUmaFolgaENinguemFolgaDuasVezes() {
        String t = criar("xadrez", null, "suico", 5);
        Map<String, Cliente> todos = inscrever(t, 5);
        comecar(t);
        Set<String> folgaram = new HashSet<>();
        for (int n = 1; n <= 5; n++) {
            JsonNode rodada = esperarRodada(t, n);
            assertEquals(2, rodada.get("partidas").size());
            assertEquals(1, rodada.get("folgas").size());
            assertTrue(folgaram.add(rodada.get("folgas").get(0).asString()), "a folga roda entre os inscritos");
            for (JsonNode p : rodada.get("partidas")) abandona(todos, p, 1);
        }
        esperarEstado(t, "encerrado");
        assertEquals(5, folgaram.size());
        double soma = 0;
        for (JsonNode l : detalhe(t).get("classificacao")) soma += l.get("pontos").asDouble();
        assertEquals(10 + 5, soma, 1e-9, "dez partidas e cinco folgas, um ponto cada");
    }

    @Test
    void noEmpateDePontosFicaNaFrenteQuemEnfrentouOsMaisFortes() {
        String t = criar("damas", null, "suico", 3);
        Map<String, Cliente> todos = inscrever(t, 8);
        List<String> ordem = new ArrayList<>(todos.keySet());
        comecar(t);
        // vence sempre quem se inscreveu depois: a ordem de inscrição não serve de desempate por acaso
        for (int n = 1; n <= 3; n++)
            for (JsonNode p : esperarRodada(t, n).get("partidas"))
                abandona(todos, p, ordem.indexOf(apelido(p, 0)) < ordem.indexOf(apelido(p, 1)) ? 0 : 1);
        esperarEstado(t, "encerrado");
        Map<String, Double> pontos = new LinkedHashMap<>();
        for (JsonNode l : detalhe(t).get("classificacao")) pontos.put(l.get("apelido").asString(), l.get("pontos").asDouble());
        Map<String, Double> dosAdversarios = new LinkedHashMap<>();
        for (JsonNode r : rodadas(t))
            for (JsonNode p : r.get("partidas")) {
                dosAdversarios.merge(apelido(p, 0), pontos.get(apelido(p, 1)), Double::sum);
                dosAdversarios.merge(apelido(p, 1), pontos.get(apelido(p, 0)), Double::sum);
            }
        String anterior = null;
        Set<Double> diferentes = new HashSet<>();
        for (String quem : pontos.keySet()) {
            if (anterior != null && pontos.get(anterior).equals(pontos.get(quem)))
                assertTrue(dosAdversarios.get(anterior) >= dosAdversarios.get(quem),
                        anterior + " está na frente de " + quem + " com adversários mais fracos: " + dosAdversarios);
            if (pontos.get(quem) == 2.0) diferentes.add(dosAdversarios.get(quem));
            anterior = quem;
        }
        assertTrue(diferentes.size() > 1, "o teste não vale nada se todos tiverem a mesma soma");
    }

    @Test
    void quemNaoApareceNaoSeguraARodada() {
        String t = criar("damas", null, "suico", 1);
        Map<String, Cliente> todos = inscrever(t, 2);
        comecar(t);
        JsonNode p = esperarRodada(t, 1).get("partidas").get(0);
        relogio.avancar(Duration.ofHours(1));
        esperarEstado(t, "encerrado");
        assertEquals(apelido(p, 1), detalhe(t).get("campeao").asString(), "perde quem estava com a vez");
        assertEquals("tempo", todos.get(apelido(p, 1)).get("/api/v1/partidas/" + p.get("id").asString())
                .json().get("situacao").get("motivo").asString());
    }

    @Test
    void aPartidaAnuladaEJogadaDeNovo() {
        String t = criar("damas", null, "eliminatorio", null);
        Map<String, Cliente> todos = inscrever(t, 2);
        comecar(t);
        String anulada = esperarRodada(t, 1).get("partidas").get(0).get("id").asString();
        assertEquals(200, admin.post("/api/v1/partidas/" + anulada + "/anulacao", null).status());
        long fim = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        JsonNode mesa = null;
        while (System.nanoTime() < fim) {
            JsonNode agora = rodadas(t).get(0).get("partidas");
            if (agora.size() == 1 && !agora.get(0).get("id").asString().equals(anulada)) {
                mesa = agora.get(0);
                break;
            }
            dormir();
        }
        assertNotNull(mesa, "a mesa da partida anulada não ganhou outra");
        assertEquals("andamento", detalhe(t).get("estado").asString());
        abandona(todos, mesa, 0);
        esperarEstado(t, "encerrado");
        assertEquals(apelido(mesa, 1), detalhe(t).get("campeao").asString());
    }

    @Test
    void oTorneioContinuaDepoisDoReinicio() {
        String banco = "spring.datasource.url=jdbc:h2:mem:torneio" + System.nanoTime()
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        String chave = "arena.jwt.segredo=um-segredo-de-teste-com-mais-de-32-bytes";
        String dono = "arena.admins=" + nomeDaAdmin;
        String t;
        List<Cliente> eles = new ArrayList<>();
        try (var uma = Servidores.spring(banco, chave, dono)) {
            Cliente a = Cliente.jogadorComApelidoExato(uma.url(), nomeDaAdmin);
            Resposta r = a.post("/api/v1/torneios", "{\"nome\":\"Copa\",\"jogo\":\"damas\",\"formato\":\"suico\",\"rodadas\":2,\"inicio\":\""
                    + Instant.now().plus(Duration.ofHours(1)) + "\"}");
            assertEquals(201, r.status(), r::toString);
            t = r.texto("id");
            for (int i = 0; i < 4; i++) {
                Cliente c = Cliente.jogador(uma.url(), "r" + i);
                assertEquals(201, c.post("/api/v1/torneios/" + t + "/inscricoes", null).status());
                eles.add(c);
            }
        }
        try (var outra = Servidores.spring(new Class<?>[] {RelogioDeTeste.Config.class}, banco, chave, dono)) {
            outra.bean(RelogioDeTeste.class).avancar(Duration.ofHours(2));
            Cliente olha = Cliente.anonimo(outra.url());
            JsonNode r = null;
            for (int i = 0; i < 150 && (r == null || r.isEmpty()); i++) {
                dormir();
                r = olha.get("/api/v1/torneios/" + t + "/rodadas").json();
            }
            assertEquals(1, r.size(), "a primeira rodada não saiu depois do reinício");
            assertEquals(2, r.get(0).get("partidas").size());
            assertEquals(4, olha.get("/api/v1/torneios/" + t).json().get("inscritos").asInt());
        }
    }

    @Test
    void semDoisInscritosOTorneioECancelado() {
        String t = criar("damas", null, "suico", 3);
        inscrever(t, 1);
        relogio.avancar(Duration.ofHours(2));
        esperarEstado(t, "cancelado");
        assertEquals(0, rodadas(t).size());
        assertTrue(detalhe(t).get("campeao") == null || detalhe(t).get("campeao").isNull());
    }

    // ------------------------------------------------------------------ eliminatório

    @Test
    void eliminatorioComOitoTemTresRodadasEOPrimeiroCabecaEnfrentaOOitavo() {
        String t = criar("damas", null, "eliminatorio", null);
        Map<String, Cliente> todos = inscrever(t, 8);
        List<String> ordem = new ArrayList<>(todos.keySet());
        comecar(t);
        assertEquals(3, detalhe(t).get("rodadas").asInt(), "o eliminatório calcula as rodadas: log2(8)");
        JsonNode r1 = esperarRodada(t, 1);
        assertEquals(4, r1.get("partidas").size());
        JsonNode primeira = r1.get("partidas").get(0);
        assertEquals(Set.of(ordem.get(0), ordem.get(7)), Set.of(apelido(primeira, 0), apelido(primeira, 1)),
                "1 contra 8 na primeira mesa");
        // em toda partida vence quem se inscreveu antes
        for (int n = 1; n <= 3; n++) {
            JsonNode rodada = esperarRodada(t, n);
            assertEquals(4 >> (n - 1), rodada.get("partidas").size());
            for (JsonNode p : rodada.get("partidas")) {
                int a = ordem.indexOf(apelido(p, 0)), b = ordem.indexOf(apelido(p, 1));
                abandona(todos, p, a < b ? 1 : 0);
            }
        }
        esperarEstado(t, "encerrado");
        JsonNode d = detalhe(t);
        assertEquals(ordem.get(0), d.get("campeao").asString());
        assertEquals(ordem.get(1), d.get("classificacao").get(1).get("apelido").asString(), "o vice perdeu só a final");
    }

    @Test
    void eliminatorioComSeisDaFolgaAosDoisPrimeirosCabecas() {
        String t = criar("damas", null, "eliminatorio", null);
        Map<String, Cliente> todos = inscrever(t, 6);
        List<String> ordem = new ArrayList<>(todos.keySet());
        comecar(t);
        JsonNode r1 = esperarRodada(t, 1);
        assertEquals(2, r1.get("partidas").size());
        Set<String> folgas = new HashSet<>();
        for (JsonNode f : r1.get("folgas")) folgas.add(f.asString());
        assertEquals(Set.of(ordem.get(0), ordem.get(1)), folgas);
        for (int n = 1; n <= 3; n++)
            for (JsonNode p : esperarRodada(t, n).get("partidas")) abandona(todos, p, 0);
        esperarEstado(t, "encerrado");
        assertEquals(3, rodadas(t).size());
        assertNotNull(detalhe(t).get("campeao"));
    }

    @Test
    void noEliminatorioOEmpateClassificaQuemSeInscreveuAntes() {
        String t = criar("xadrez", null, "eliminatorio", null);
        Map<String, Cliente> todos = inscrever(t, 2);
        String primeiro = todos.keySet().iterator().next();
        comecar(t);
        empatam(todos, esperarRodada(t, 1).get("partidas").get(0));
        esperarEstado(t, "encerrado");
        assertEquals(primeiro, detalhe(t).get("campeao").asString());
    }

    @Test
    void torneioDeBaralhoAUmContraUm() {
        String t = criar("baralho", "escopa", "suico", 1);
        Map<String, Cliente> todos = inscrever(t, 2);
        comecar(t);
        JsonNode p = esperarRodada(t, 1).get("partidas").get(0);
        assertEquals("escopa", p.get("variante").asString());
        abandona(todos, p, 0);
        esperarEstado(t, "encerrado");
    }

    // ------------------------------------------------------------------ o que é recusado

    @Test
    void soAdminCriaTorneio() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String corpo = "{\"nome\":\"Copa\",\"jogo\":\"damas\",\"formato\":\"suico\",\"inicio\":\"" + daquiAUmaHora() + "\"}";
        assertEquals(403, ana.post("/api/v1/torneios", corpo).status());
        assertEquals(401, Cliente.anonimo(arena.url()).post("/api/v1/torneios", corpo).status());
        assertEquals(201, admin.post("/api/v1/torneios", corpo).status());
    }

    @Test
    void pedidoMalFeitoE400ETrucoNaoCabeNumUmContraUm() {
        String inicio = daquiAUmaHora();
        Partidas.confereProblema(admin.post("/api/v1/torneios",
                "{\"nome\":\"Copa\",\"jogo\":\"damas\",\"formato\":\"mata-mata\",\"inicio\":\"" + inicio + "\"}"), 400);
        Partidas.confereProblema(admin.post("/api/v1/torneios",
                "{\"nome\":\"\",\"jogo\":\"damas\",\"formato\":\"suico\",\"inicio\":\"" + inicio + "\"}"), 400);
        Partidas.confereProblema(admin.post("/api/v1/torneios",
                "{\"nome\":\"Copa\",\"jogo\":\"damas\",\"formato\":\"suico\"}"), 400);
        Partidas.confereProblema(admin.post("/api/v1/torneios",
                "{\"nome\":\"Copa\",\"jogo\":\"baralho\",\"variante\":\"truco\",\"formato\":\"suico\",\"inicio\":\"" + inicio + "\"}"), 422);
    }

    @Test
    void inscricaoRepetidaOuDepoisDoInicioE409() {
        String t = criar("damas", null, "suico", 1);
        Map<String, Cliente> todos = inscrever(t, 2);
        Cliente primeiro = todos.values().iterator().next();
        Partidas.confereProblema(primeiro.post("/api/v1/torneios/" + t + "/inscricoes", null), 409);
        comecar(t);
        Cliente atrasado = Cliente.jogador(arena.url(), "atrasado");
        Partidas.confereProblema(atrasado.post("/api/v1/torneios/" + t + "/inscricoes", null), 409);
        assertFalse(detalhe(t).get("classificacao").toString().contains(atrasado.apelido()));
        Partidas.confereProblema(atrasado.post("/api/v1/torneios/00000000-0000-0000-0000-000000000000/inscricoes", null), 404);
    }

    @Test
    void aListaDeTorneiosEAberta() {
        String t = criar("damas", null, "suico", 2);
        JsonNode lista = Cliente.anonimo(arena.url()).get("/api/v1/torneios").json();
        boolean achou = false;
        for (JsonNode x : lista) if (x.get("id").asString().equals(t)) achou = true;
        assertTrue(achou);
        assertEquals(0, rodadas(t).size(), "antes do início não há rodada");
    }
}
