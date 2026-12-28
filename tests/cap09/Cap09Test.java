package cap09;

import static apoio.Partidas.ABERTURA_COM_CAPTURA_DUPLA;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;

import apoio.Cliente;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Cap. 9: jogador, partida e lance ficam em tabelas. A partida sobrevive ao desligar a Arena. */
class Cap09Test {

    @TempDir
    Path pasta;

    String banco() {
        return "spring.datasource.url=jdbc:h2:file:" + pasta.resolve("arena") + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
    }

    @Test
    void aPartidaSobreviveAoReinicio() throws Exception {
        String id;
        Cliente ana;
        Cliente beto;
        try (var arena = Servidores.spring(banco())) {
            ana = Cliente.jogador(arena.url(), "ana");
            beto = Cliente.jogador(arena.url(), "beto");
            id = Partidas.damas(ana, beto);
            jogar(ana, id, 1, ABERTURA_COM_CAPTURA_DUPLA[0]);
            jogar(beto, id, 2, ABERTURA_COM_CAPTURA_DUPLA[1]);
            jogar(ana, id, 3, ABERTURA_COM_CAPTURA_DUPLA[2]);
        }
        try (var arena = Servidores.spring(banco())) {
            Cliente beto2 = Cliente.deNovo(arena.url(), beto);
            Resposta r = beto2.get("/api/v1/partidas/" + id);
            assertEquals(200, r.status(), r::toString);
            assertEquals(3, r.json().get("numero").asInt());
            assertEquals(1, r.json().get("estado").get("vez").asInt());
            jogar(beto2, id, 4, ABERTURA_COM_CAPTURA_DUPLA[3]);
        }
        assertEquals(true, Files.list(pasta).findAny().isPresent(), "o banco ficou em arquivo");
    }

    @Test
    void osLancesVoltamNaOrdemEmQueForamJogados() {
        try (var arena = Servidores.spring()) {
            Cliente ana = Cliente.jogador(arena.url(), "ana");
            Cliente beto = Cliente.jogador(arena.url(), "beto");
            String id = Partidas.damas(ana, beto);
            Cliente[] quem = {ana, beto, ana, beto};
            for (int i = 0; i < 4; i++) jogar(quem[i], id, i + 1, ABERTURA_COM_CAPTURA_DUPLA[i]);
            var lances = ana.get("/api/v1/partidas/" + id + "/lances").json();
            for (int i = 0; i < 4; i++) {
                assertEquals(i + 1, lances.get(i).get("numero").asInt());
                assertEquals(ABERTURA_COM_CAPTURA_DUPLA[i], lances.get(i).get("lance").get("texto").asString());
                assertEquals(i % 2, lances.get(i).get("assento").asInt());
            }
        }
    }

    @Test
    void umaPartidaSemLancesTambemVolta() {
        String id;
        Cliente ana;
        try (var arena = Servidores.spring(banco())) {
            ana = Cliente.jogador(arena.url(), "ana");
            id = Partidas.contraComputador(ana);
        }
        try (var arena = Servidores.spring(banco())) {
            Resposta r = Cliente.deNovo(arena.url(), ana).get("/api/v1/partidas/" + id);
            assertEquals(200, r.status(), r::toString);
            assertEquals(0, r.json().get("numero").asInt());
        }
    }

    @Test
    void quemTrocaDeApelidoContinuaDonoDaPartida() {
        String id;
        Cliente beto;
        String novo = "aninha_" + System.nanoTime() % 1_000_000;
        try (var arena = Servidores.spring(banco())) {
            Cliente ana = Cliente.jogador(arena.url(), "ana");
            beto = Cliente.jogador(arena.url(), "beto");
            id = Partidas.damas(ana, beto);
            jogar(ana, id, 1, ABERTURA_COM_CAPTURA_DUPLA[0]);
            jogar(beto, id, 2, ABERTURA_COM_CAPTURA_DUPLA[1]);
            int linhas = arena.bean(JdbcClient.class).sql("update jogador set apelido = :novo where apelido = :velho")
                    .param("novo", novo).param("velho", ana.apelido()).update();
            assertEquals(1, linhas, "o apelido mora numa linha só");
        }
        try (var arena = Servidores.spring(banco())) {
            Cliente ana = Cliente.jogadorComApelidoExato(arena.url(), novo);
            var assentos = ana.get("/api/v1/partidas/" + id).json().get("assentos");
            assertEquals(novo, assentos.get(0).get("apelido").asString(), "o assento guarda o código, e não o apelido");
            assertEquals(beto.apelido(), assentos.get(1).get("apelido").asString());
            jogar(ana, id, 3, ABERTURA_COM_CAPTURA_DUPLA[2]);
        }
    }

    @Test
    void oLanceRecusadoNaoFicaNoBanco() {
        String id;
        Cliente ana;
        try (var arena = Servidores.spring(banco())) {
            ana = Cliente.jogador(arena.url(), "ana");
            Cliente beto = Cliente.jogador(arena.url(), "beto");
            id = Partidas.damas(ana, beto);
            jogar(ana, id, 1, "23-19");
            Partidas.confereProblema(Partidas.damas(beto, id, 2, "9-18"), 422);
        }
        try (var arena = Servidores.spring(banco())) {
            Resposta r = Cliente.deNovo(arena.url(), ana).get("/api/v1/partidas/" + id);
            assertEquals(200, r.status(), r::toString);
            assertEquals(1, r.json().get("numero").asInt(), "só o lance aceito volta depois do reinício");
            assertEquals(1, r.json().get("estado").get("vez").asInt());
        }
    }
}
