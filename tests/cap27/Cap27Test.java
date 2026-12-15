package cap27;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.ComJuizFalso;
import apoio.Partidas;
import apoio.Servidores;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.concurrent.atomic.AtomicInteger;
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
 * O teste embrulha o DataSource da Arena e conta os comandos SQL que leem a tabela elo.
 */
class Cap27Test {

    static final AtomicInteger LEITURAS_DO_ELO = new AtomicInteger();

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
                        if ((m.getName().equals("prepareStatement")) && args != null && args[0] instanceof String sql
                                && sql.toLowerCase().matches("(?s).*\\bfrom\\s+elo\\b.*"))
                            LEITURAS_DO_ELO.incrementAndGet();
                        return chamar(c, m, args);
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
}
