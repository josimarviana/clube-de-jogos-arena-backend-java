package cap22;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import aluno.partidas.Placar;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 22: concorrência. Dois cliques rápidos mandam o mesmo número: um lance entra, o outro leva 409.
 * Quem olha nunca vê um lance pela metade, e uma partida lenta não segura as outras.
 * Se um teste estoura o tempo, procure uma trava que ficou fechada.
 */
@Timeout(15)
class Cap22Test {

    static final String INICIAL = "b.b.b.b.";        // a fileira de onde saem 23-19 e 23-18

    static Servidores.Ligado arena;

    Cliente ana;
    Cliente beto;
    ExecutorService fios;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring(new Class<?>[] {ComPlacarQuePara.class});
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    @BeforeEach
    void doisJogadores() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        fios = Executors.newCachedThreadPool();
    }

    @AfterEach
    void soltar() {
        PLACAR.soltar(false);
        fios.shutdownNow();
    }

    // ------------------------------------------------------------------ dois pedidos no mesmo número

    @RepeatedTest(5)
    void doisLancesComOMesmoNumeroUmEntraOutroNao() throws Exception {
        String id = Partidas.damas(ana, beto);
        List<Integer> status = aoMesmoTempo(2, () -> Partidas.damas(ana, id, 1, "23-19").status());
        confereUmSo(status);
        assertEquals(1, ana.get("/api/v1/partidas/" + id + "/lances").json().size());
    }

    @Test
    void dezCliquesNumLanceSoUmEntra() throws Exception {
        String id = Partidas.damas(ana, beto);
        List<Integer> status = aoMesmoTempo(10, () -> Partidas.damas(ana, id, 1, "23-19").status());
        confereUmSo(status);
        assertEquals(1, numero(ana, id));
    }

    @Test
    void doisDestinosParaAMesmaPecaSoUmVale() throws Exception {
        for (int vez = 0; vez < 30; vez++) {
            String id = Partidas.damas(ana, beto);
            Resposta[] r = juntos(() -> Partidas.damas(ana, id, 1, "23-19"), () -> Partidas.damas(ana, id, 1, "23-18"));
            List<Integer> status = List.of(r[0].status(), r[1].status());
            confereUmSo(status);
            JsonNode lances = beto.get("/api/v1/partidas/" + id + "/lances").json();
            assertEquals(1, lances.size());
            assertEquals(status.get(0) == 201 ? "23-19" : "23-18", lances.get(0).get("lance").get("texto").asString(),
                    "o lance guardado é o de quem recebeu 201");
        }
    }

    @Test
    void doisCliquesNumLanceIlegalNaoMudamNada() throws Exception {
        String id = Partidas.damas(ana, beto);
        assertEquals(List.of(422, 422), aoMesmoTempo(2, () -> Partidas.damas(ana, id, 1, "23-14").status()));
        assertEquals(0, numero(ana, id));
        assertEquals(201, noPrazo(() -> Partidas.damas(ana, id, 1, "23-19")).status(), "um erro não deixa a trava fechada");
    }

    @Test
    void seOsDoisAbandonamJuntosSoUmPerde() throws Exception {
        for (int vez = 0; vez < 10; vez++) {
            String id = Partidas.damas(ana, beto);
            Resposta[] r = juntos(() -> ana.post("/api/v1/partidas/" + id + "/abandono", "{}"),
                    () -> beto.post("/api/v1/partidas/" + id + "/abandono", "{}"));
            assertEquals(1, Arrays.stream(r).filter(x -> x.status() == 409).count(), () -> Arrays.toString(r));
            JsonNode eventos = ana.get("/api/v1/partidas/" + id + "/eventos?depois=0").json();
            assertEquals(1, eventos.size(), "a partida só acaba uma vez");
            int vencedor = r[0].status() == 409 ? 0 : 1;       // quem abandonou depois não abandonou
            assertEquals(vencedor, eventos.get(0).get("situacao").get("vencedores").get(0).asInt());
        }
    }

    // ------------------------------------------------------------------ quem olha

    @Test
    void quemOlhaNaoVeOLancePelaMetade() throws Exception {
        String id = Partidas.damas(ana, beto);
        PLACAR.parar(id);
        Future<Resposta> lance = fios.submit(() -> Partidas.damas(ana, id, 1, "23-19"));
        PLACAR.esperarParado();
        Future<JsonNode> olhada = fios.submit(() -> beto.get("/api/v1/partidas/" + id).json());
        Thread.sleep(300);
        PLACAR.soltar(false);
        assertEquals(201, lance.get(10, TimeUnit.SECONDS).status());
        JsonNode p = olhada.get(10, TimeUnit.SECONDS);
        boolean antes = p.get("estado").get("tabuleiro").get(5).asString().equals(INICIAL);
        assertEquals(antes ? 0 : 1, p.get("numero").asInt(), () -> "o tabuleiro e o número contam histórias diferentes: " + p);
        assertEquals(antes ? 0 : 1, p.get("estado").get("vez").asInt());
    }

    // ------------------------------------------------------------------ uma partida e as outras

    @Test
    void partidasDiferentesNaoSeAtrapalham() throws Exception {
        List<Callable<Resposta>> lances = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String id = Partidas.contraComputador(ana);
            lances.add(() -> Partidas.damas(ana, id, 1, "23-19"));
        }
        for (Resposta r : juntos(lances)) assertEquals(201, r.status(), r::toString);
    }

    @Test
    void umaPartidaLentaNaoSeguraAsOutras() throws Exception {
        String lenta = Partidas.damas(ana, beto);
        String outra = Partidas.damas(ana, beto);
        PLACAR.parar(lenta);
        Future<Resposta> lance = fios.submit(() -> Partidas.damas(ana, lenta, 1, "23-19"));
        PLACAR.esperarParado();
        assertEquals(201, noPrazo(() -> Partidas.damas(ana, outra, 1, "23-19")).status());
        assertEquals(200, noPrazo(() -> beto.get("/api/v1/partidas/" + outra)).status());
        assertEquals(201, noPrazo(() -> ana.post("/api/v1/partidas", "{\"jogo\":\"damas\"}")).status(), "abrir outra partida");
        assertEquals(false, lance.isDone(), "a lenta ainda está gravando");
        PLACAR.soltar(false);
        assertEquals(201, lance.get(10, TimeUnit.SECONDS).status());
    }

    @Test
    @Timeout(60)
    void trezentasPessoasAssistindoNaoParamAArena() throws Exception {
        try (Servidores.Ligado cheia = Servidores.spring("arena.espera=PT12S");
             HttpClient http = HttpClient.newHttpClient()) {
            Cliente carla = Cliente.jogador(cheia.url(), "carla");
            String id = Partidas.contraComputador(carla);
            HttpRequest assistir = HttpRequest.newBuilder(URI.create(cheia.url() + "/api/v1/partidas/" + id + "/eventos?depois=0"))
                    .timeout(Duration.ofSeconds(30)).build();
            List<CompletableFuture<HttpResponse<String>>> plateia = new ArrayList<>();
            for (int i = 0; i < 300; i++) {
                plateia.add(http.sendAsync(assistir, HttpResponse.BodyHandlers.ofString()));
                if (i % 50 == 49) Thread.sleep(200);
            }
            Resposta r = noPrazo(() -> Partidas.damas(carla, id, 1, "23-19"));
            assertEquals(201, r.status(), r::toString);
            for (var p : plateia) assertTrue(p.get(5, TimeUnit.SECONDS).body().contains("23-19"), "todos veem o lance na hora");
        }
    }

    // ------------------------------------------------------------------ quando o banco recusa, e o último guarda

    @Test
    void quemEsperavaATravaNaoHerdaOLanceQueFalhou() throws Exception {
        String id = Partidas.damas(ana, beto);
        PLACAR.parar(id);
        Future<Resposta> primeiro = fios.submit(() -> Partidas.damas(ana, id, 1, "23-19"));
        PLACAR.esperarParado();
        Future<Resposta> segundo = fios.submit(() -> Partidas.damas(ana, id, 1, "23-18"));
        Thread.sleep(500);                                      // o segundo já espera a vez dele
        PLACAR.soltar(true);
        assertEquals(500, primeiro.get(10, TimeUnit.SECONDS).status());
        assertEquals(201, segundo.get(10, TimeUnit.SECONDS).status(), "o primeiro lance não valeu: a vez ainda é da ana");
        assertEquals(1, numero(beto, id));
    }

    @Test
    @Timeout(60)
    void dezCliquesNumaPartidaQueEstavaSoNoBanco() throws Exception {
        String banco = banco();
        try (Servidores.Ligado uma = Servidores.spring(banco)) {
            Cliente carla = Cliente.jogador(uma.url(), "carla");
            Cliente dani = Cliente.jogador(uma.url(), "dani");
            for (int vez = 0; vez < 3; vez++) {
                String id = Partidas.damas(carla, dani);
                try (Servidores.Ligado religada = Servidores.spring(banco)) {
                    Cliente deNovo = Cliente.deNovo(religada.url(), carla);
                    confereUmSo(aoMesmoTempo(10, () -> Partidas.damas(deNovo, id, 1, "23-19").status()));
                }
            }
        }
    }

    @Test
    @Timeout(60)
    void duasArenasNoMesmoBancoSoUmLanceEntra() throws Exception {
        String banco = banco();
        try (Servidores.Ligado uma = Servidores.spring(banco); Servidores.Ligado outra = Servidores.spring(banco)) {
            Cliente aqui = Cliente.jogador(uma.url(), "carla");
            Cliente ali = Cliente.deNovo(outra.url(), aqui);
            for (int vez = 0; vez < 20; vez++) {
                String id = Partidas.contraComputador(aqui);
                ali.get("/api/v1/partidas/" + id);              // as duas têm a partida na memória
                Resposta[] r = juntos(() -> Partidas.damas(aqui, id, 1, "23-19"), () -> Partidas.damas(ali, id, 1, "23-18"));
                confereUmSo(List.of(r[0].status(), r[1].status()));
            }
        }
    }

    // ------------------------------------------------------------------ apoio

    static void confereUmSo(List<Integer> status) {
        assertEquals(1, status.stream().filter(s -> s == 201).count(), status::toString);
        assertEquals(status.size() - 1, status.stream().filter(s -> s == 409).count(), status::toString);
    }

    static int numero(Cliente c, String id) {
        return c.get("/api/v1/partidas/" + id).json().get("numero").asInt();
    }

    static String banco() {
        return "spring.datasource.url=jdbc:h2:mem:d" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
    }

    /** Uma resposta que não pode demorar: quem espera uma trava alheia estoura o prazo. */
    Resposta noPrazo(Callable<Resposta> pedido) throws Exception {
        return fios.submit(pedido).get(5, TimeUnit.SECONDS);
    }

    @SafeVarargs
    final Resposta[] juntos(Callable<Resposta>... pedidos) throws Exception {
        return juntos(List.of(pedidos)).toArray(Resposta[]::new);
    }

    /** Todos os fios esperam a largada e saem juntos. */
    <T> List<T> juntos(List<Callable<T>> pedidos) throws Exception {
        CountDownLatch prontos = new CountDownLatch(pedidos.size());
        CountDownLatch largada = new CountDownLatch(1);
        List<Future<T>> f = new ArrayList<>();
        for (Callable<T> p : pedidos) f.add(fios.submit(() -> {
            prontos.countDown();
            largada.await();
            return p.call();
        }));
        prontos.await();
        largada.countDown();
        List<T> r = new ArrayList<>();
        for (Future<T> x : f) r.add(x.get(8, TimeUnit.SECONDS));
        return r;
    }

    List<Integer> aoMesmoTempo(int vezes, Callable<Integer> pedido) throws Exception {
        return juntos(java.util.Collections.nCopies(vezes, pedido));
    }

    static final PlacarQuePara PLACAR = new PlacarQuePara();

    @Configuration(proxyBeanMethods = false)
    static class ComPlacarQuePara {
        @Bean
        @Primary
        Placar placarQuePara() {
            return PLACAR;
        }
    }

    /** Um placar que para no meio da gravação de uma partida, até o teste mandar seguir ou falhar. */
    static final class PlacarQuePara implements Placar {
        private volatile String alvo;
        private volatile boolean falhar;
        private CountDownLatch parado = new CountDownLatch(1);
        private CountDownLatch seguir = new CountDownLatch(1);

        void parar(String partida) {
            parado = new CountDownLatch(1);
            seguir = new CountDownLatch(1);
            falhar = false;
            alvo = partida;
        }

        void esperarParado() throws InterruptedException {
            assertTrue(parado.await(5, TimeUnit.SECONDS), "o lance devia ter chegado ao placar");
        }

        void soltar(boolean comErro) {
            falhar = comErro;
            alvo = null;
            seguir.countDown();
        }

        @Override
        public void lanceJogado(UUID partida, int numero, int assento) {
            if (!partida.toString().equals(alvo)) return;
            parado.countDown();
            try {
                seguir.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (falhar) throw new IllegalStateException("o placar caiu de propósito (teste do cap. 22)");
        }

        @Override
        public long lances(UUID partida) {
            return 0;
        }
    }
}
