package cap05;

import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import aluno.partidas.Juizes;
import apoio.Cliente;
import apoio.ComJuizFalso;
import apoio.JuizFalso;
import apoio.Partidas;
import apoio.Servidores;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Cap. 5: o servidor recebe os juízes por injeção (a interface aluno.partidas.Juizes).
 * Com um juiz falso no lugar, o servidor obedece ao juiz falso, sem mudar uma linha do controlador.
 */
class Cap05Test {

    static Servidores.Ligado falsa;
    static Servidores.Ligado verdadeira;

    @BeforeAll
    static void ligar() {
        falsa = Servidores.spring(new Class<?>[] {ComJuizFalso.class});
        verdadeira = Servidores.spring();
    }

    @AfterAll
    static void desligar() {
        falsa.close();
        verdadeira.close();
    }

    @Test
    void comOJuizFalsoValeARegraDoJuizFalso() {
        Cliente ana = Cliente.jogador(falsa.url(), "ana");
        Cliente beto = Cliente.jogador(falsa.url(), "beto");
        String id = Partidas.damas(ana, beto);
        jogar(ana, id, 1, "1-5");
        jogar(beto, id, 2, "32-28");
        assertEquals(JuizFalso.TABULEIRO.get(0),
                ana.get("/api/v1/partidas/" + id).json().get("estado").get("tabuleiro").get(0).asString(),
                "o estado vem do juiz que o servidor recebeu");
    }

    @Test
    void comOJuizFalsoUmLanceDeVerdadeERecusado() {
        Cliente ana = Cliente.jogador(falsa.url(), "ana");
        Cliente beto = Cliente.jogador(falsa.url(), "beto");
        String id = Partidas.damas(ana, beto);
        assertEquals(422, Partidas.damas(ana, id, 1, "23-19").status(), "23-19 vale nas damas, mas não para o juiz falso");
    }

    @Test
    void comOJuizDeVerdadeORegistroAchaDamasEXadrez() {
        Juizes juizes = verdadeira.bean(Juizes.class);
        assertTrue(juizes.doJogo("damas").isPresent());
        assertTrue(juizes.doJogo("xadrez").isPresent());
        assertTrue(juizes.doJogo("domino").isEmpty());
    }

    @Test
    void comOJuizDeVerdadeOLanceDoJuizFalsoERecusado() {
        Cliente ana = Cliente.jogador(verdadeira.url(), "ana");
        Cliente beto = Cliente.jogador(verdadeira.url(), "beto");
        String id = Partidas.damas(ana, beto);
        assertEquals(422, Partidas.damas(ana, id, 1, "1-5").status());
    }
}
