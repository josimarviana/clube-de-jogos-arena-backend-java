package cap04;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import apoio.ArenaCompartilhada;
import apoio.Cliente;
import apoio.Servidor;
import cap01.TestesDoCap01;
import cap02.TestesDoCap02;
import cap03.TestesDoCap03;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Cap. 4: a mesma Arena, agora em Spring Boot. Os testes dos caps. 1 a 3 passam iguais. */
class Cap04Test {

    static final ArenaCompartilhada ARENA = new ArenaCompartilhada();

    @AfterAll
    static void desligar() {
        ARENA.desligarDeVez();
    }

    @Nested
    class OsTestesDoCap01NoSpring extends TestesDoCap01 {
        @Override
        protected Servidor ligar() {
            return ARENA.emprestada();
        }
    }

    @Nested
    class OsTestesDoCap02NoSpring extends TestesDoCap02 {
        @Override
        protected Servidor ligar() {
            return ARENA.emprestada();
        }
    }

    @Nested
    class OsTestesDoCap03NoSpring extends TestesDoCap03 {
        @Override
        protected Servidor ligar() {
            return ARENA.emprestada();
        }
    }

    @Test
    void aArenaSpringRespondeJson() {
        Cliente ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        var r = ana.post("/api/v1/partidas", "{\"jogo\":\"damas\"}");
        assertEquals(201, r.status(), r::toString);
        assertNotNull(ana.get("/api/v1/partidas/" + r.texto("id")).json(), "a partida vem em JSON");
    }
}
