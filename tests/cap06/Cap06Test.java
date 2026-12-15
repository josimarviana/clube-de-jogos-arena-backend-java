package cap06;

import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import apoio.ArenaCompartilhada;
import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cap. 6: o que sai da Arena são DTOs em record. O juiz é caixa-preta: nada de dentro dele vaza. */
class Cap06Test {

    static final ArenaCompartilhada ARENA = new ArenaCompartilhada();
    static final Set<String> CAMPOS_DA_PARTIDA = Set.of("id", "jogo", "variante", "regra", "assentos", "situacao",
            "numero", "estado", "meuAssento", "relogio", "ultimoEvento");

    Cliente ana;
    Cliente beto;

    @AfterAll
    static void desligar() {
        ARENA.desligarDeVez();
    }

    @BeforeEach
    void contas() {
        ana = Cliente.jogador(ARENA.ligado().url(), "ana");
        beto = Cliente.jogador(ARENA.ligado().url(), "beto");
    }

    @Test
    void aPartidaSoTemOsCamposDoContrato() {
        String id = Partidas.damas(ana, beto);
        jogar(ana, id, 1, "23-19");
        Resposta r = ana.get("/api/v1/partidas/" + id);
        Set<String> campos = new HashSet<>(r.json().propertyNames());
        campos.removeAll(CAMPOS_DA_PARTIDA);
        assertTrue(campos.isEmpty(), "campos fora do contrato: " + campos);
        assertEquals(1, r.json().get("numero").asInt());
        assertEquals(2, r.json().get("assentos").size());
    }

    @Test
    void nadaDoJuizNemDoBancoVaza() {
        String id = Partidas.damas(ana, beto);
        jogar(ana, id, 1, "23-19");
        for (String caminho : new String[] {"", "/lances", "/eventos?depois=0"}) {
            String corpo = ana.get("/api/v1/partidas/" + id + caminho).corpo().toLowerCase();
            for (String proibido : new String[] {"semente", "hibernate", "classe", "class\"", "senha"})
                assertFalse(corpo.contains(proibido), proibido + " apareceu em " + caminho + ": " + corpo);
        }
    }

    @Test
    void osLancesJogadosVemEmOrdemComOsCamposDoContrato() {
        String id = Partidas.damas(ana, beto);
        jogar(ana, id, 1, "23-19");
        jogar(beto, id, 2, "9-14");
        Resposta r = ana.get("/api/v1/partidas/" + id + "/lances");
        assertEquals(200, r.status());
        assertEquals(2, r.json().size());
        assertEquals("9-14", r.json().get(1).get("lance").get("texto").asString());
        assertEquals(Set.of("numero", "assento", "lance", "em"), new HashSet<>(r.json().get(0).propertyNames()));
    }

    @Test
    void osLancesLegaisSaoDeQuemTemAVez() {
        String id = Partidas.damas(ana, beto);
        Resposta r = ana.get("/api/v1/partidas/" + id + "/lances-legais");
        assertEquals(200, r.status());
        assertEquals(7, r.json().size(), "as brancas têm 7 lances na abertura");
        assertEquals(0, beto.get("/api/v1/partidas/" + id + "/lances-legais").json().size(), "não é a vez das pretas");
    }

    @Test
    void noBaralhoCadaUmVeSoAPropriaMao() {
        Resposta r = ana.post("/api/v1/partidas", "{\"jogo\":\"baralho\",\"variante\":\"vinte-e-um\",\"adversarios\":[\""
                + beto.apelido() + "\"]}");
        Assumptions.assumeTrue(r.status() == 201, "o juiz de baralho chega no cap. 24");
        String id = r.texto("id");
        var deAna = ana.get("/api/v1/partidas/" + id).json().get("estado");
        var deBeto = beto.get("/api/v1/partidas/" + id).json().get("estado");
        assertEquals(0, deAna.get("jogador").asInt());
        assertEquals(1, deBeto.get("jogador").asInt());
        assertFalse(deAna.toString().contains(deBeto.get("mao").toString()), "a mão do beto aparece para a ana");
    }
}
