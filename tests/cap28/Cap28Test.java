package cap28;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import aluno.avisos.Aviso;
import aluno.avisos.Avisos;
import aluno.avisos.Carteiro;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Servidores;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Cap. 28: avisos pela caixa de saída. O lance grava o aviso na transação dele; um trabalhador separado chama o
 * Carteiro. O teste troca o Carteiro por um correio de mentira que pode demorar e falhar de propósito.
 * Avisos esperados: "sua-vez" para a pessoa que ficou com a vez, "fim" para cada pessoa da mesa (nunca o computador).
 */
class Cap28Test {

    /** O correio de mentira: guarda o que entregou, conta as tentativas, demora e falha quando o teste manda. */
    static class Correio implements Carteiro {
        final List<Aviso> entregues = new CopyOnWriteArrayList<>();
        final Map<String, AtomicInteger> tentativas = new ConcurrentHashMap<>();
        final Map<String, Integer> falharVezes = new ConcurrentHashMap<>();
        volatile long demoraMs = 0;

        @Override
        public void entregar(Aviso a) throws Exception {
            int t = tentativas.computeIfAbsent(a.id(), k -> new AtomicInteger()).incrementAndGet();
            if (t <= falharVezes.getOrDefault(a.apelido(), 0)) throw new IllegalStateException("o correio caiu");
            if (demoraMs > 0) Thread.sleep(demoraMs);
            entregues.add(a);
        }
    }

    static final Correio CORREIO = new Correio();

    @Configuration(proxyBeanMethods = false)
    static class ComCorreio {
        @Bean
        @Primary
        Carteiro correioDeTeste() {
            return CORREIO;
        }
    }

    static Servidores.Ligado arena;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring(new Class<?>[] {ComCorreio.class});
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static List<Aviso> para(Cliente c) {
        return CORREIO.entregues.stream().filter(a -> a.apelido().equals(c.apelido())).toList();
    }

    static Aviso esperar(Predicate<Aviso> qual, Duration ate) {
        long fim = System.nanoTime() + ate.toNanos();
        while (System.nanoTime() < fim) {
            for (Aviso a : CORREIO.entregues) if (qual.test(a)) return a;
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
        fail("o aviso não chegou; chegaram " + CORREIO.entregues);
        return null;
    }

    @Test
    void depoisDoLanceQuemFicouComAVezRecebeSuaVez() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        Partidas.jogar(ana, id, 1, "23-19");
        Aviso a = esperar(x -> x.apelido().equals(beto.apelido()), Duration.ofSeconds(5));
        assertEquals("sua-vez", a.tipo());
        assertEquals(UUID.fromString(id), a.partida());
        assertTrue(para(ana).isEmpty(), "quem jogou não recebe aviso de vez");
    }

    @Test
    void oCarteiroLentoNaoAtrasaOLance() throws Exception {
        CORREIO.demoraMs = 3000;
        try {
            Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
            String id = Partidas.damas(ana, beto);
            long inicio = System.nanoTime();
            Partidas.jogar(ana, id, 1, "23-19");
            Partidas.jogar(beto, id, 2, "9-14");
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            assertTrue(ms < 2000, "os dois lances levaram " + ms + " ms: o lance esperou o carteiro");
            esperar(x -> x.apelido().equals(ana.apelido()), Duration.ofSeconds(15));
        } finally {
            CORREIO.demoraMs = 0;
        }
    }

    @Test
    void oMesmoAvisoPublicadoDuasVezesChegaUmaVez() throws Exception {
        Avisos avisos = arena.bean(Avisos.class);
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Aviso a = new Aviso("teste:" + UUID.randomUUID(), ana.apelido(), "sua-vez", null, "sua vez");
        assertTrue(avisos.publicar(a));
        assertFalse(avisos.publicar(a), "o segundo com o mesmo id é recusado");
        esperar(x -> x.id().equals(a.id()), Duration.ofSeconds(5));
        Thread.sleep(800);
        assertEquals(1, CORREIO.entregues.stream().filter(x -> x.id().equals(a.id())).count());
        assertFalse(avisos.publicar(a), "nem depois de entregue ele volta para a fila");
    }

    @Test
    void oAvisoQueFalhaETentadoDeNovo() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        CORREIO.falharVezes.put(beto.apelido(), 2);
        String id = Partidas.damas(ana, beto);
        Partidas.jogar(ana, id, 1, "23-19");
        Aviso a = esperar(x -> x.apelido().equals(beto.apelido()), Duration.ofSeconds(10));
        assertEquals(3, CORREIO.tentativas.get(a.id()).get(), "duas falhas e a terceira entrega");
        assertEquals(1, para(beto).size());
    }

    @Test
    void oFimAvisaAsPessoasENuncaOComputador() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        assertEquals(200, ana.post("/api/v1/partidas/" + id + "/abandono", null).status());
        Aviso fim = esperar(x -> x.apelido().equals(ana.apelido()) && x.tipo().equals("fim"), Duration.ofSeconds(5));
        assertEquals(UUID.fromString(id), fim.partida());
        for (Aviso a : CORREIO.entregues)
            if (UUID.fromString(id).equals(a.partida())) assertEquals(ana.apelido(), a.apelido(), "o computador não recebe aviso");
    }

    @Test
    void oLanceRecusadoNaoDeixaAviso() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        assertEquals(422, Partidas.damas(ana, id, 1, "21-18").status());
        Thread.sleep(800);
        assertTrue(para(beto).isEmpty(), "sem lance guardado, sem aviso");
    }
}
