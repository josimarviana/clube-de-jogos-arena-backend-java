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
import java.util.ArrayList;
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
 * Avisos esperados: "comecou" para cada pessoa da mesa, "sua-vez" para a pessoa que ficou com a vez depois de um
 * lance e "fim" para cada pessoa da mesa. O computador nunca recebe.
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

    static List<Aviso> para(Cliente c, String tipo) {
        return CORREIO.entregues.stream().filter(a -> a.apelido().equals(c.apelido()) && a.tipo().equals(tipo)).toList();
    }

    static Aviso esperar(Cliente c, String tipo) {
        return esperar(a -> a.apelido().equals(c.apelido()) && a.tipo().equals(tipo), Duration.ofSeconds(10));
    }

    static Aviso avulso(Cliente c) {
        return new Aviso("teste:" + UUID.randomUUID(), c.apelido(), "sua-vez", null, "É a sua vez");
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
    void aPartidaQueAbreAvisaAsPessoasDaMesa() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        UUID id = UUID.fromString(Partidas.damas(ana, beto));
        assertEquals(id, esperar(ana, "comecou").partida());
        assertEquals(id, esperar(beto, "comecou").partida());
        Cliente caio = Cliente.jogador(arena.url(), "caio");
        UUID sozinho = UUID.fromString(Partidas.contraComputador(caio));
        assertEquals(sozinho, esperar(caio, "comecou").partida());
        for (Aviso a : CORREIO.entregues)
            if (sozinho.equals(a.partida())) assertEquals(caio.apelido(), a.apelido(), "o computador não recebe aviso");
    }

    @Test
    void depoisDoLanceQuemFicouComAVezRecebeSuaVez() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        Partidas.jogar(ana, id, 1, "23-19");
        assertEquals(UUID.fromString(id), esperar(beto, "sua-vez").partida());
        assertTrue(para(ana, "sua-vez").isEmpty(), "quem jogou não recebe aviso de vez");
    }

    @Test
    void oCarteiroLentoNaoAtrasaOLance() throws Exception {
        CORREIO.demoraMs = 3000;
        try {
            Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
            long inicio = System.nanoTime();
            String id = Partidas.damas(ana, beto);
            Partidas.jogar(ana, id, 1, "23-19");
            Partidas.jogar(beto, id, 2, "9-14");
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            assertTrue(ms < 2000, "abrir e jogar dois lances levou " + ms + " ms: alguém esperou o carteiro");
            esperar(x -> x.apelido().equals(ana.apelido()) && x.tipo().equals("sua-vez"), Duration.ofSeconds(30));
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
        Aviso a = esperar(beto, "sua-vez");
        assertEquals(3, CORREIO.tentativas.get(a.id()).get(), "duas falhas e a terceira entrega");
        assertEquals(1, para(beto, "sua-vez").size());
    }

    @Test
    void oFimAvisaAsPessoasENuncaOComputador() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        assertEquals(200, ana.post("/api/v1/partidas/" + id + "/abandono", null).status());
        Aviso fim = esperar(ana, "fim");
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
        assertTrue(para(beto, "sua-vez").isEmpty(), "sem lance guardado, sem aviso");
    }

    @Test
    void oAvisoQueSempreFalhaNaoSeguraOsOutros() {
        Avisos avisos = arena.bean(Avisos.class);
        Cliente semCaixa = Cliente.jogador(arena.url(), "sem"), ana = Cliente.jogador(arena.url(), "ana");
        CORREIO.falharVezes.put(semCaixa.apelido(), Integer.MAX_VALUE);
        for (int i = 0; i < 60; i++) avisos.publicar(avulso(semCaixa));
        avisos.publicar(avulso(ana));
        esperar(ana, "sua-vez");
    }

    /** O carteiro lento não pode ocupar o fio dos outros trabalhos de hora marcada: a fila, os relógios, os torneios. */
    @Test
    void oCarteiroLentoNaoParaOsOutrosTrabalhos() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        CORREIO.demoraMs = 12_000;
        try {
            Aviso lento = avulso(ana);
            arena.bean(Avisos.class).publicar(lento);
            for (int i = 0; i < 100 && !CORREIO.tentativas.containsKey(lento.id()); i++) dormir(50);
            assertTrue(CORREIO.tentativas.containsKey(lento.id()), "o carteiro nem foi chamado");
            CORREIO.demoraMs = 0;
            for (Cliente c : List.of(ana, beto))
                assertEquals(202, c.post("/api/v1/fila", "{\"jogo\":\"xadrez\"}").status());
            esperar(x -> x.apelido().equals(ana.apelido()) && x.tipo().equals("comecou"), Duration.ofSeconds(8));
        } finally {
            CORREIO.demoraMs = 0;
        }
    }

    @Test
    void aArenaQueVoltaEntregaOQueFicou() {
        String banco = bancoNovo();
        Aviso a;
        try (Servidores.Ligado uma = Servidores.spring(new Class<?>[] {ComCorreio.class}, banco)) {
            Cliente ana = Cliente.jogador(uma.url(), "ana");
            a = avulso(ana);
            CORREIO.falharVezes.put(ana.apelido(), Integer.MAX_VALUE);
            uma.bean(Avisos.class).publicar(a);
        }
        CORREIO.falharVezes.remove(a.apelido());
        try (Servidores.Ligado outra = Servidores.spring(new Class<?>[] {ComCorreio.class}, banco)) {
            esperar(x -> x.id().equals(a.id()), Duration.ofSeconds(40));
        }
    }

    @Test
    void duasArenasNoMesmoBancoNaoRepetemOAviso() {
        String banco = bancoNovo();
        CORREIO.demoraMs = 300;                                  // tempo para a outra ver o mesmo aviso
        try (Servidores.Ligado uma = Servidores.spring(new Class<?>[] {ComCorreio.class}, banco);
             Servidores.Ligado outra = Servidores.spring(new Class<?>[] {ComCorreio.class}, banco)) {
            Cliente ana = Cliente.jogador(uma.url(), "ana");
            List<Aviso> todos = new ArrayList<>();
            for (int i = 0; i < 40; i++) todos.add(avulso(ana));
            for (Aviso a : todos) (todos.indexOf(a) % 2 == 0 ? uma : outra).bean(Avisos.class).publicar(a);
            for (Aviso a : todos) esperar(x -> x.id().equals(a.id()), Duration.ofSeconds(20));
            dormir(500);
            for (Aviso a : todos) assertEquals(1, CORREIO.tentativas.get(a.id()).get(), "o carteiro levou o mesmo aviso duas vezes");
        } finally {
            CORREIO.demoraMs = 0;
        }
    }

    static String bancoNovo() {
        return "spring.datasource.url=jdbc:h2:mem:a" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
    }

    static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
