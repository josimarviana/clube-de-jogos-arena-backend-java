package cap27;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.ComJuizFalso;
import apoio.Partidas;
import apoio.Servidores;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 27: o ranking em cache. A segunda consulta igual não vai ao banco; quando uma partida termina (o lance
 * que acaba com ela), o ranking daquele jogo sai do cache e a próxima consulta já mostra o Elo novo.
 * O teste embrulha o DataSource da Arena e conta os comandos SQL que leem a tabela elo. Ele também sabe segurar
 * uma leitura no meio: o banco já respondeu, e quem perguntou ainda não recebeu.
 */
class Cap27Test {

    static final AtomicInteger LEITURAS_DO_ELO = new AtomicInteger();

    /** Uma leitura parada depois de o banco responder. */
    static final class Demora {
        final CountDownLatch leu = new CountDownLatch(1), siga = new CountDownLatch(1);
        volatile boolean desistiu;

        void passar() throws InterruptedException {
            leu.countDown();
            desistiu = !siga.await(5, TimeUnit.SECONDS);    // quem espera a leitura para limpar o cache não trava o teste
        }
    }

    /** A próxima leitura da tabela elo que devolver uma lista (order by) para aqui, uma vez só. */
    static final AtomicReference<Demora> SEGURAR = new AtomicReference<>();

    /** Embrulha o DataSource: cada prepareStatement/createStatement que lê "from elo" conta um. */
    @Configuration(proxyBeanMethods = false)
    static class ContaSql {
        @Bean
        static BeanPostProcessor embrulharDataSource() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String nome) {
                    if (!(bean instanceof DataSource ds)) return bean;
                    return Proxy.newProxyInstance(DataSource.class.getClassLoader(), new Class<?>[] {DataSource.class},
                            (p, m, args) -> {
                                Object r = chamar(ds, m, args);
                                return r instanceof Connection c ? conexao(c) : r;
                            });
                }
            };
        }

        static Connection conexao(Connection c) {
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class},
                    (p, m, args) -> {
                        Object r = chamar(c, m, args);
                        if (!m.getName().equals("prepareStatement") || !(args[0] instanceof String sql)
                                || !sql.toLowerCase().matches("(?s).*\\bfrom\\s+elo\\b.*")) return r;
                        LEITURAS_DO_ELO.incrementAndGet();
                        return sql.toLowerCase().contains("order by") ? comando((PreparedStatement) r) : r;
                    });
        }

        static PreparedStatement comando(PreparedStatement c) {
            return (PreparedStatement) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[] {PreparedStatement.class}, (p, m, args) -> {
                        Object r = chamar(c, m, args);
                        Demora d = m.getName().equals("executeQuery") ? SEGURAR.getAndSet(null) : null;
                        if (d != null) d.passar();
                        return r;
                    });
        }

        static Object chamar(Object alvo, java.lang.reflect.Method m, Object[] args) throws Throwable {
            try {
                return m.invoke(alvo, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
    }

    static Servidores.Ligado arena;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring(new Class<?>[] {ContaSql.class, ComJuizFalso.class});
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static JsonNode ranking(String jogo) {
        return Cliente.anonimo(arena.url()).get("/api/v1/ranking?jogo=" + jogo).json();
    }

    /** Com o juiz falso, a partida acaba no quarto lance e as brancas (quem abriu) vencem. */
    static void brancasVencem(Cliente brancas, Cliente pretas) {
        String id = Partidas.damas(brancas, pretas);
        Partidas.jogar(brancas, id, 1, "1-5");
        Partidas.jogar(pretas, id, 2, "32-28");
        Partidas.jogar(brancas, id, 3, "1-5");
        Partidas.jogar(pretas, id, 4, "32-28");
        assertTrue(brancas.get("/api/v1/partidas/" + id).json().get("situacao").get("terminou").asBoolean());
    }

    static Integer eloNoRanking(JsonNode ranking, Cliente c) {
        for (JsonNode l : ranking) if (l.get("apelido").asString().equals(c.apelido())) return l.get("elo").asInt();
        return null;
    }

    @Test
    void aSegundaConsultaNaoVaiAoBanco() {
        brancasVencem(Cliente.jogador(arena.url(), "ana"), Cliente.jogador(arena.url(), "beto"));
        ranking("damas");
        int antes = LEITURAS_DO_ELO.get();
        JsonNode primeira = ranking("damas");
        JsonNode segunda = ranking("damas");
        ranking("damas");
        assertEquals(antes, LEITURAS_DO_ELO.get(), "o ranking já estava em cache: nenhuma leitura da tabela elo");
        assertEquals(primeira, segunda);
    }

    @Test
    void oLanceQueTerminaAPartidaTiraORankingDoCache() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        JsonNode velho = ranking("damas");
        ranking("damas");
        assertEquals(null, eloNoRanking(velho, ana));
        brancasVencem(ana, beto);
        int antes = LEITURAS_DO_ELO.get();
        JsonNode novo = ranking("damas");
        assertTrue(LEITURAS_DO_ELO.get() > antes, "depois do fim da partida, o ranking é lido de novo");
        assertEquals(1216, eloNoRanking(novo, ana));
        assertEquals(1184, eloNoRanking(novo, beto));
    }

    @Test
    void cadaJogoTemSeuCache() {
        ranking("xadrez");
        ranking("damas");
        int antes = LEITURAS_DO_ELO.get();
        brancasVencem(Cliente.jogador(arena.url(), "caio"), Cliente.jogador(arena.url(), "duda"));
        int depoisDoFim = LEITURAS_DO_ELO.get();
        ranking("xadrez");
        assertEquals(depoisDoFim, LEITURAS_DO_ELO.get(), "terminar uma partida de damas não mexe no ranking do xadrez");
        ranking("damas");
        assertTrue(LEITURAS_DO_ELO.get() > depoisDoFim);
        assertTrue(depoisDoFim >= antes);
    }

    @Test
    void cemPedidosJuntosFazemUmaConta() throws Exception {
        brancasVencem(Cliente.jogador(arena.url(), "gabi"), Cliente.jogador(arena.url(), "hugo"));   // o cache esvaziou
        int antes = LEITURAS_DO_ELO.get();
        Demora demora = new Demora();
        SEGURAR.set(demora);
        Set<JsonNode> respostas = new HashSet<>();
        try (var fios = Executors.newFixedThreadPool(100)) {
            List<Future<JsonNode>> pedidos = new ArrayList<>();
            for (int i = 0; i < 100; i++) pedidos.add(fios.submit(() -> ranking("damas")));
            assertTrue(demora.leu.await(10, TimeUnit.SECONDS), "ninguém foi ao banco");
            Thread.sleep(300);                                          // tempo para os outros chegarem
            demora.siga.countDown();
            for (var p : pedidos) respostas.add(p.get());
        }
        assertEquals(1, LEITURAS_DO_ELO.get() - antes, "o cache estava vazio, e cada um fez a sua conta");
        assertEquals(1, respostas.size());
    }

    @Test
    void aLeituraQueComecouAntesDoFimNaoFicaGuardada() throws Exception {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), beto = Cliente.jogador(arena.url(), "beto");
        brancasVencem(Cliente.jogador(arena.url(), "gabi"), Cliente.jogador(arena.url(), "hugo"));   // o cache esvaziou
        Demora demora = new Demora();
        SEGURAR.set(demora);
        try (var fio = Executors.newSingleThreadExecutor()) {
            Future<JsonNode> atrasado = fio.submit(() -> ranking("damas"));
            assertTrue(demora.leu.await(10, TimeUnit.SECONDS), "ninguém foi ao banco");
            brancasVencem(ana, beto);                                    // acaba com a leitura no ar
            assertFalse(demora.desistiu, "o lance que termina a partida ficou esperando a leitura do ranking");
            demora.siga.countDown();
            assertEquals(null, eloNoRanking(atrasado.get(), ana), "ele perguntou antes do fim");
        }
        assertEquals(1216, eloNoRanking(ranking("damas"), ana), "a resposta velha ficou no cache");
    }

    /** Aqui o juiz é o de verdade: o xadrez que empata é o afogamento do cap. 25. */
    @Test
    void oEmpateTambemMudaORanking() {
        try (var outra = Servidores.spring()) {
            Cliente ana = Cliente.jogador(outra.url(), "ana"), beto = Cliente.jogador(outra.url(), "beto");
            assertEquals(null, eloNoRanking(ana.get("/api/v1/ranking?jogo=xadrez").json(), ana));
            Partidas.empatar(ana, beto, Partidas.xadrez(ana, beto));
            assertEquals(1200, eloNoRanking(ana.get("/api/v1/ranking?jogo=xadrez").json(), ana));
        }
    }

    @Test
    void oJogoQueNaoExisteContinua400() {
        for (int i = 0; i < 2; i++)
            Partidas.confereProblema(Cliente.anonimo(arena.url()).get("/api/v1/ranking?jogo=domino"), 400);
    }
}
