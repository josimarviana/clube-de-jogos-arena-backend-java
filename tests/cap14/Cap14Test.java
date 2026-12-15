package cap14;

import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.Cliente;
import apoio.ComJuizFalso;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Cap. 14: testes com o motor falso. O juiz falso aceita qualquer coisa que ele mesmo propõe;
 * quem cuida da vez, do número e do fim da partida é o servidor.
 */
class Cap14Test {

    static Servidores.Ligado arena;
    Cliente ana;
    Cliente beto;
    String id;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring(new Class<?>[] {ComJuizFalso.class});
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    @BeforeEach
    void partida() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        id = Partidas.damas(ana, beto);
    }

    @Test
    void jogarDuasVezesSeguidasERecusado() {
        jogar(ana, id, 1, "1-5");
        Resposta r = Partidas.damas(ana, id, 2, "32-28");
        assertEquals(409, r.status(), r::toString);
        assertEquals("/erros/fora-da-vez", r.texto("type"));
    }

    @Test
    void quemNaoTemAVezNaoJoga() {
        Resposta r = Partidas.damas(beto, id, 1, "32-28");
        assertEquals(409, r.status(), r::toString);
    }

    @Test
    void numeroJaUsadoERecusado() {
        jogar(ana, id, 1, "1-5");
        Resposta r = Partidas.damas(beto, id, 1, "32-28");
        assertEquals(409, r.status(), r::toString);
        assertEquals("/erros/numero-ocupado", r.texto("type"));
    }

    @Test
    void numeroPuladoERecusado() {
        assertEquals(400, Partidas.damas(ana, id, 3, "1-5").status());
    }

    @Test
    void quandoOJuizEncerraNinguemMaisJoga() {
        jogar(ana, id, 1, "1-5");
        jogar(beto, id, 2, "32-28");
        jogar(ana, id, 3, "1-5");
        jogar(beto, id, 4, "32-28");
        Resposta p = ana.get("/api/v1/partidas/" + id);
        assertTrue(p.json().get("situacao").get("terminou").asBoolean());
        assertEquals(0, p.json().get("situacao").get("vencedores").get(0).asInt());
        Resposta r = Partidas.damas(ana, id, 5, "1-5");
        assertEquals(409, r.status(), r::toString);
        assertEquals("/erros/partida-encerrada", r.texto("type"));
    }
}
