package cap22;

import static org.junit.jupiter.api.Assertions.assertEquals;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/** Cap. 22: concorrência. Dois cliques rápidos mandam o mesmo número: um lance entra, o outro leva 409. */
class Cap22Test {

    static Servidores.Ligado arena;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring();
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static List<Integer> aoMesmoTempo(int vezes, Callable<Integer> pedido) throws Exception {
        CountDownLatch largada = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(vezes)) {
            List<Future<Integer>> f = new ArrayList<>();
            for (int i = 0; i < vezes; i++) f.add(pool.submit(() -> {
                largada.await();
                return pedido.call();
            }));
            largada.countDown();
            List<Integer> status = new ArrayList<>();
            for (Future<Integer> x : f) status.add(x.get());
            return status;
        }
    }

    @RepeatedTest(5)
    void doisLancesComOMesmoNumeroUmEntraOutroNao() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        List<Integer> status = aoMesmoTempo(2, () -> Partidas.damas(ana, id, 1, "23-19").status());
        assertEquals(1, status.stream().filter(s -> s == 201).count(), status::toString);
        assertEquals(1, status.stream().filter(s -> s == 409).count(), status::toString);
        assertEquals(1, ana.get("/api/v1/partidas/" + id + "/lances").json().size());
    }

    @Test
    void dezCliquesNumLanceSoUmEntra() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        List<Integer> status = aoMesmoTempo(10, () -> Partidas.damas(ana, id, 1, "23-19").status());
        assertEquals(1, status.stream().filter(s -> s == 201).count(), status::toString);
        assertEquals(9, status.stream().filter(s -> s == 409).count(), status::toString);
        assertEquals(1, ana.get("/api/v1/partidas/" + id).json().get("numero").asInt());
    }

    @Test
    void partidasDiferentesNaoSeAtrapalham() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 8; i++) ids.add(Partidas.contraComputador(ana));
        List<Integer> vez = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5, 6, 7));
        List<Integer> status = aoMesmoTempo(8, () -> {
            int i;
            synchronized (vez) {
                i = vez.remove(0);
            }
            return Partidas.damas(ana, ids.get(i), 1, "23-19").status();
        });
        assertEquals(List.of(201, 201, 201, 201, 201, 201, 201, 201), status);
    }
}
