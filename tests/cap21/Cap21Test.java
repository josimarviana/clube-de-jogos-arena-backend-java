package cap21;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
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

/** Cap. 21: fila e emparelhamento. Quem entra recebe a partida pelo aviso partida-criada (GET /fila/eventos). */
class Cap21Test {

    static Servidores.Ligado arena;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring();
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    static int entrar(Cliente c, String jogo) {
        Resposta r = c.post("/api/v1/fila", "{\"jogo\":\"" + jogo + "\"}");
        assertEquals(202, r.status(), r::toString);
        return r.json().get("ultimoEvento").asInt();
    }

    static String aviso(Cliente c, int depois) {
        for (JsonNode e : c.get("/api/v1/fila/eventos?depois=" + depois).json())
            if (e.get("tipo").asString().equals("partida-criada")) return e.get("partida").asString();
        return null;
    }

    @Test
    void dezNaFilaViramCincoPartidas() {
        List<Cliente> dez = new ArrayList<>();
        Map<Cliente, Integer> depois = new HashMap<>();
        for (int i = 0; i < 10; i++) {
            Cliente c = Cliente.jogador(arena.url(), "j" + i);
            dez.add(c);
            depois.put(c, entrar(c, "damas"));
        }
        Map<String, Set<String>> partidas = new HashMap<>();
        for (Cliente c : dez) {
            String id = aviso(c, depois.get(c));
            assertTrue(id != null, c.apelido() + " não recebeu partida");
            partidas.computeIfAbsent(id, k -> new HashSet<>()).add(c.apelido());
        }
        assertEquals(5, partidas.size());
        partidas.values().forEach(par -> assertEquals(2, par.size()));
    }

    @Test
    void quemSaiDaFilaNaoEEmparelhado() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        Cliente caio = Cliente.jogador(arena.url(), "caio");
        int antesAna = entrar(ana, "xadrez");
        assertEquals(204, ana.delete("/api/v1/fila").status());
        int antesBeto = entrar(beto, "xadrez");
        entrar(caio, "xadrez");
        String id = aviso(beto, antesBeto);
        assertTrue(id != null);
        var assentos = beto.get("/api/v1/partidas/" + id).json().get("assentos");
        Set<String> quem = new HashSet<>();
        assentos.forEach(a -> quem.add(a.get("apelido").asString()));
        assertEquals(Set.of(beto.apelido(), caio.apelido()), quem);
        assertEquals(null, aviso(ana, antesAna), "ana saiu da fila e mesmo assim ganhou partida");
    }

    @Test
    void jogosDiferentesNaoSeMisturam() {
        Cliente ana = Cliente.jogador(arena.url(), "ana");
        Cliente beto = Cliente.jogador(arena.url(), "beto");
        int a = entrar(ana, "damas");
        int b = entrar(beto, "xadrez");
        assertEquals(null, aviso(ana, a));
        assertEquals(null, aviso(beto, b));
        ana.delete("/api/v1/fila");
        beto.delete("/api/v1/fila");
    }
}
