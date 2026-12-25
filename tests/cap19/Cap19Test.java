package cap19;

import static apoio.Partidas.confereProblema;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Cap. 19: papéis. Jogador joga; árbitro também anula partidas; admin também cria torneios.
 * Quem é árbitro vem da configuração arena.arbitros e quem é admin, de arena.admins (listas de apelidos separados
 * por vírgula); o papel vai dentro do token. Nem o árbitro anula uma partida em que ele joga.
 */
class Cap19Test {

    static Servidores.Ligado arena;
    static String nomeDoArbitro = "rita_" + Long.toString(System.nanoTime() % 1_000_000, 36);
    static String nomeDaAdmin = "diretora_" + Long.toString(System.nanoTime() % 1_000_000, 36);

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring("arena.arbitros=outra_pessoa," + nomeDoArbitro, "arena.admins=" + nomeDaAdmin);
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static Resposta anular(Cliente quem, String id) {
        return quem.post("/api/v1/partidas/" + id + "/anulacao", null);
    }

    static Cliente arbitra() {
        return Cliente.jogadorComApelidoExato(arena.url(), nomeDoArbitro);
    }

    @Test
    void jogadorNaoAnulaPartida() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        confereProblema(anular(ana, id), 403);
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        confereProblema(anular(beto, id), 403);   // nem quem está de fora, a pedido dela
        assertFalse(ana.get("/api/v1/partidas/" + id).json().get("situacao").get("terminou").asBoolean(), "a partida segue");
        Partidas.jogar(ana, id, 1, "23-19");
    }

    @Test
    void arbitroAnulaPartida() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente rita = Cliente.jogadorComApelidoExato(arena.url(), nomeDoArbitro);
        String id = Partidas.contraComputador(ana);
        var r = rita.post("/api/v1/partidas/" + id + "/anulacao", null);
        assertEquals(200, r.status(), r::toString);
        var situacao = ana.get("/api/v1/partidas/" + id).json().get("situacao");
        assertTrue(situacao.get("terminou").asBoolean());
        assertEquals(0, situacao.get("vencedores").size(), "na partida anulada ninguém vence");
        assertEquals("anulada", situacao.get("motivo").asString());
        assertEquals(409, Partidas.damas(ana, id, 1, "23-19").status(), "partida anulada não aceita lance");
    }

    @Test
    void semTokenNinguemAnula() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        assertEquals(401, Cliente.anonimo(arena.url()).post("/api/v1/partidas/" + id + "/anulacao", null).status());
    }

    @Test
    void adminTambemAnula() {
        String id = Partidas.contraComputador(Cliente.jogador(arena.url(), "ana"));
        Cliente diretora = Cliente.jogadorComApelidoExato(arena.url(), nomeDaAdmin);
        assertEquals(200, anular(diretora, id).status());
    }

    @Test
    void arbitroNaoAnulaAPartidaEmQueJoga() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), rita = arbitra();
        String id = Partidas.damas(ana, rita);
        confereProblema(anular(rita, id), 403);
        assertFalse(ana.get("/api/v1/partidas/" + id).json().get("situacao").get("terminou").asBoolean());
    }

    @Test
    void soSeAnulaPartidaQueExisteEQueCorre() {
        Cliente ana = Cliente.jogador(arena.url(), "ana"), rita = arbitra();
        String id = Partidas.contraComputador(ana);
        assertEquals(200, ana.post("/api/v1/partidas/" + id + "/abandono", null).status());
        confereProblema(anular(rita, id), 409);
        assertEquals("abandono", ana.get("/api/v1/partidas/" + id).json().get("situacao").get("motivo").asString());
        confereProblema(anular(rita, "00000000-0000-4000-8000-000000000000"), 404);
    }

    @Test
    void aAnulacaoChegaAQuemAcompanha() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        String id = Partidas.contraComputador(ana);
        assertEquals(200, anular(arbitra(), id).status());
        var eventos = Cliente.anonimo(arena.url()).get("/api/v1/partidas/" + id + "/eventos?depois=0").json();
        var ultimo = eventos.get(eventos.size() - 1);
        assertEquals("fim", ultimo.get("tipo").asString());
        assertEquals("anulada", ultimo.get("situacao").get("motivo").asString());
    }

    @Test
    void aAnuladaContinuaAnuladaDepoisDeReligar(@TempDir Path pasta) {
        String banco = "spring.datasource.url=jdbc:h2:file:" + pasta.resolve("arena")
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        String id;
        try (var antes = Servidores.spring(banco, "arena.arbitros=" + nomeDoArbitro)) {
            id = Partidas.contraComputador(Cliente.jogador(antes.url(), "ana"));
            assertEquals(200, anular(Cliente.jogadorComApelidoExato(antes.url(), nomeDoArbitro), id).status());
        }
        try (var depois = Servidores.spring(banco)) {
            var situacao = Cliente.anonimo(depois.url()).get("/api/v1/partidas/" + id).json().get("situacao");
            assertTrue(situacao.get("terminou").asBoolean());
            assertEquals("anulada", situacao.get("motivo").asString());
            assertEquals(0, situacao.get("vencedores").size());
        }
    }

    @Test
    void oPerfilMostraOPapel() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        arbitra();
        assertEquals("jogador", ana.get("/api/v1/jogadores/" + ana.apelido()).texto("papel"));
        assertEquals("arbitro", ana.get("/api/v1/jogadores/" + nomeDoArbitro).texto("papel"));
    }

    @Test
    void criarTorneioEDoAdmin() {
        String torneio = "{\"nome\":\"Copa do Clube\",\"jogo\":\"damas\"}";
        assertEquals(401, Cliente.anonimo(arena.url()).post("/api/v1/torneios", torneio).status());
        confereProblema(Cliente.jogador(arena.url(), "ana").post("/api/v1/torneios", torneio), 403);
        confereProblema(arbitra().post("/api/v1/torneios", torneio), 403);
        int admin = Cliente.jogadorComApelidoExato(arena.url(), nomeDaAdmin).post("/api/v1/torneios", torneio).status();
        assertTrue(admin != 401 && admin != 403, "a rota só chega no cap. 26, mas a porta já deixa o admin passar: " + admin);
    }
}
