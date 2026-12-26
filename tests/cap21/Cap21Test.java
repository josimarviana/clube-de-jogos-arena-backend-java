package cap21;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Cap. 21: a fila de espera. Quem entra recebe a partida pelo aviso partida-criada (GET /fila/eventos).
 * O nível é o número de vitórias no jogo (do cap. 25 em diante, o Elo): os parecidos jogam logo; os outros esperam um pouco.
 */
class Cap21Test {

    static final int PRAZO = 20_000;   // ms: quanto o teste espera por um par

    static Servidores.Ligado arena;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring();
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    /** Alguém na fila: o cliente e o número do último aviso que ele já viu. */
    record NaFila(Cliente cliente, int depois) {

        static NaFila entrar(Cliente c, String jogo) {
            Resposta r = c.post("/api/v1/fila", "{\"jogo\":\"" + jogo + "\"}");
            assertEquals(202, r.status(), r::toString);
            return new NaFila(c, r.json().get("ultimoEvento").asInt());
        }

        /** Uma pergunta só: segura a resposta por ESPERA e devolve o que houver. */
        JsonNode perguntar() {
            Resposta r = cliente.get("/api/v1/fila/eventos?depois=" + depois);
            assertEquals(200, r.status(), r::toString);
            return r.json();
        }

        void ninguemAinda() {
            assertEquals(0, perguntar().size(), cliente.apelido() + " não devia ter partida");
        }

        /** Pergunta de novo até chegar um aviso, como um jogo faria. */
        JsonNode aviso() {
            long limite = System.currentTimeMillis() + PRAZO;
            while (System.currentTimeMillis() < limite) {
                JsonNode avisos = perguntar();
                if (avisos.size() > 0) {
                    assertEquals("partida-criada", avisos.get(0).get("tipo").asString());
                    return avisos.get(0);
                }
            }
            return null;
        }

        String partida() {
            JsonNode aviso = aviso();
            return aviso == null ? null : aviso.get("partida").asString();
        }
    }

    static Cliente jogador(String nome) {
        return Cliente.jogador(arena.url(), nome);
    }

    /** Alguém que já venceu tantas partidas de damas (o adversário abandona). */
    static Cliente comVitorias(String nome, int quantas) {
        Cliente c = jogador(nome);
        Cliente treino = jogador("treino");
        for (int i = 0; i < quantas; i++)
            assertEquals(200, treino.post("/api/v1/partidas/" + Partidas.damas(c, treino) + "/abandono", null).status());
        return c;
    }

    static List<String> assentos(Cliente c, String partida) {
        List<String> quem = new ArrayList<>();
        c.get("/api/v1/partidas/" + partida).json().get("assentos").forEach(a -> quem.add(a.get("apelido").asString()));
        return quem;
    }

    @Test
    void dezNaFilaViramCincoPartidas() {
        List<NaFila> dez = new ArrayList<>();
        for (int i = 0; i < 10; i++) dez.add(NaFila.entrar(jogador("j" + i), "damas"));
        Map<String, Set<String>> partidas = new HashMap<>();
        for (NaFila n : dez) {
            String id = n.partida();
            assertNotNull(id, n.cliente().apelido() + " não recebeu partida");
            partidas.computeIfAbsent(id, k -> new HashSet<>()).add(n.cliente().apelido());
        }
        assertEquals(5, partidas.size());
        partidas.forEach((id, par) -> assertEquals(par, new HashSet<>(assentos(dez.getFirst().cliente(), id))));
    }

    @Test
    void quemChegouPrimeiroFicaComOPrimeiroAssento() {
        NaFila ana = NaFila.entrar(comVitorias("ana", 8), "xadrez");    // vencer nas damas não conta no xadrez
        NaFila beto = NaFila.entrar(jogador("beto"), "xadrez");
        String id = ana.partida();
        assertEquals(id, beto.partida(), "os dois recebem a mesma partida");
        assertEquals(List.of(ana.cliente().apelido(), beto.cliente().apelido()), assentos(ana.cliente(), id));
        new NaFila(ana.cliente(), ana.depois() + 1).ninguemAinda();     // com a partida, saíram da fila
    }

    @Test
    void cadaUmComAlguemDoSeuNivel() {
        Cliente forte = comVitorias("forte", 5);
        Cliente veterana = comVitorias("veterana", 6);
        NaFila novato = NaFila.entrar(jogador("novato"), "damas");
        NaFila f = NaFila.entrar(forte, "damas");
        novato.ninguemAinda();
        NaFila v = NaFila.entrar(veterana, "damas");
        NaFila novata = NaFila.entrar(jogador("novata"), "damas");
        assertEquals(Set.of(forte.apelido(), veterana.apelido()), new HashSet<>(assentos(forte, f.partida())));
        assertEquals(novato.partida(), novata.partida());
        assertNotNull(v.partida());
    }

    @Test
    void semNinguemDoNivelAEsperaAcabaJuntando() {
        NaFila forte = NaFila.entrar(comVitorias("forte", 3), "damas");
        NaFila novato = NaFila.entrar(jogador("novato"), "damas");
        forte.ninguemAinda();
        String id = forte.partida();
        assertNotNull(id, "só há os dois na fila, e ninguém os juntou em " + PRAZO + " ms");
        assertEquals(id, novato.partida());
    }

    @Test
    void quemSaiDaFilaNaoEEmparelhado() {
        NaFila ana = NaFila.entrar(jogador("ana"), "xadrez");
        assertEquals(204, ana.cliente().delete("/api/v1/fila").status());
        assertEquals(204, ana.cliente().delete("/api/v1/fila").status(), "sair de novo não é erro");
        NaFila beto = NaFila.entrar(jogador("beto"), "xadrez");
        NaFila caio = NaFila.entrar(jogador("caio"), "xadrez");
        assertEquals(Set.of(beto.cliente().apelido(), caio.cliente().apelido()),
                new HashSet<>(assentos(beto.cliente(), beto.partida())));
        ana.ninguemAinda();
    }

    @Test
    void jogosDiferentesNaoSeMisturam() {
        NaFila ana = NaFila.entrar(jogador("ana"), "damas");
        NaFila beto = NaFila.entrar(jogador("beto"), "xadrez");
        ana.ninguemAinda();
        beto.ninguemAinda();
        ana.cliente().delete("/api/v1/fila");
        beto.cliente().delete("/api/v1/fila");
    }

    @Test
    void quemTrocaDeJogoSaiDaOutraFila() {
        Cliente ana = jogador("ana");
        NaFila.entrar(ana, "damas");
        NaFila noXadrez = NaFila.entrar(ana, "xadrez");
        NaFila beto = NaFila.entrar(jogador("beto"), "damas");
        beto.ninguemAinda();
        noXadrez.ninguemAinda();
        ana.delete("/api/v1/fila");
        beto.cliente().delete("/api/v1/fila");
    }

    @Test
    void entrarDuasVezesNaoEJogarConsigo() {
        Cliente ana = jogador("ana");
        NaFila.entrar(ana, "xadrez");
        NaFila naFila = NaFila.entrar(ana, "xadrez");
        naFila.ninguemAinda();
        NaFila beto = NaFila.entrar(jogador("beto"), "xadrez");
        assertEquals(beto.partida(), naFila.partida());
        assertEquals(1, naFila.perguntar().size(), "um lugar na fila, uma partida");
    }

    @Test
    void oAvisoVelhoNaoVoltaNaProximaVez() {
        Cliente ana = jogador("ana");
        Cliente beto = jogador("beto");
        NaFila.entrar(ana, "xadrez");
        String primeira = NaFila.entrar(beto, "xadrez").partida();
        NaFila deNovo = NaFila.entrar(ana, "xadrez");
        assertEquals(1, deNovo.depois(), "o ultimoEvento é o último aviso de antes de entrar");
        deNovo.ninguemAinda();
        NaFila.entrar(beto, "xadrez");
        JsonNode aviso = deNovo.aviso();
        assertNotNull(aviso, "a segunda partida não chegou");
        assertEquals(2, aviso.get("numero").asInt());
        assertNotEquals(primeira, aviso.get("partida").asString());
    }

    @Test
    void semTokenOuComJogoQueNaoExisteEPedidoRecusado() {
        Cliente ninguem = Cliente.anonimo(arena.url());
        assertEquals(401, ninguem.post("/api/v1/fila", "{\"jogo\":\"damas\"}").status());
        assertEquals(401, ninguem.get("/api/v1/fila/eventos?depois=0").status());
        assertEquals(401, ninguem.delete("/api/v1/fila").status());
        Cliente ana = jogador("ana");
        Partidas.confereProblema(ana.post("/api/v1/fila", "{\"jogo\":\"gamao\"}"), 400);
        Partidas.confereProblema(ana.post("/api/v1/fila", "{}"), 400);
        Partidas.confereProblema(ana.get("/api/v1/fila/eventos?depois=-1"), 400);
        assertNull(ana.get("/api/v1/fila/eventos?depois=0").json().get(0));
    }
}
