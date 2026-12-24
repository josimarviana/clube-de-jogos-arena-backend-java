package cap18;

import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import apoio.ArenaCompartilhada;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** Cap. 18: JWT. Dizer o apelido no cabeçalho não basta mais: quem joga mostra o token. */
class Cap18Test {

    static final ArenaCompartilhada ARENA = new ArenaCompartilhada();

    @AfterAll
    static void desligar() {
        ARENA.desligarDeVez();
    }

    @Test
    void soASenhaCertaDaToken() {
        Cliente ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        Resposta certa = entrar(ana.apelido(), Cliente.SENHA);
        assertEquals(200, certa.status(), certa::toString);
        assertNotNull(certa.texto("token"));
        assertEquals(401, entrar(ana.apelido(), "senha-ruim-123").status());
        assertEquals(401, entrar("ninguem_aqui", Cliente.SENHA).status());
    }

    static Resposta entrar(String apelido, String senha) {
        return Cliente.anonimo(ARENA.ligado().url()).post("/api/v1/sessoes",
                "{\"apelido\":\"" + apelido + "\",\"senha\":\"" + senha + "\"}");
    }

    @Test
    void semTokenDa401() {
        Cliente ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        Cliente beto = Cliente.jogador(ARENA.ligado().url(), "beto");
        String id = Partidas.damas(ana, beto);
        ana.usarToken(null);
        assertEquals(401, Partidas.damas(ana, id, 1, "23-19").status(), "o cabeçalho X-Apelido sozinho não vale mais");
        assertEquals(401, Cliente.anonimo(ARENA.ligado().url()).post("/api/v1/partidas", "{\"jogo\":\"damas\"}").status());
    }

    @Test
    void tokenDeOutroJogadorNaoJogaNoLugarDele() {
        Cliente ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        Cliente beto = Cliente.jogador(ARENA.ligado().url(), "beto");
        Cliente caio = Cliente.jogador(ARENA.ligado().url(), "caio");
        String id = Partidas.damas(ana, beto);
        assertEquals(403, Partidas.damas(caio, id, 1, "23-19").status(), "caio não joga esta partida");
        assertEquals(409, Partidas.damas(beto, id, 1, "23-19").status(), "com o token do beto, o lance é do beto, e não é a vez dele");
        jogar(ana, id, 1, "23-19");
    }

    @Test
    void tokenAdulteradoDa401() {
        Cliente ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        String id = Partidas.contraComputador(ana);
        String t = ana.token();
        ana.usarToken(t.substring(0, t.length() - 3) + (t.endsWith("AAA") ? "BBB" : "AAA"));
        assertEquals(401, Partidas.damas(ana, id, 1, "23-19").status());
    }

    @Test
    void tokenVencidoDa401() throws Exception {
        try (var arena = Servidores.spring("arena.jwt.validade=PT1S")) {
            Cliente ana = Cliente.jogador(arena.url(), "ana");
            String id = Partidas.contraComputador(ana);
            Thread.sleep(2500);
            assertEquals(401, Partidas.damas(ana, id, 1, "23-19").status());
        }
    }
}
