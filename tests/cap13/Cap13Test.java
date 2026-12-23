package cap13;

import static apoio.Partidas.ABERTURA_COM_CAPTURA_DUPLA;
import static apoio.Partidas.jogar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import aluno.ranking.RankingDoMes;
import aluno.ranking.Vencedor;
import apoio.Cliente;
import apoio.ComPlacarDeTeste;
import apoio.Partidas;
import apoio.Resposta;
import apoio.Servidores;
import java.nio.file.Path;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Cap. 13: o lance e o placar (aluno.partidas.Placar) entram na mesma transação.
 * Se o placar falha no meio, o lance também não fica: nem no banco, nem na partida em memória.
 * E o lance que termina a partida leva junto o fim e a vitória: tudo fica, ou nada fica.
 */
class Cap13Test {

    static Servidores.Ligado arena;
    Cliente ana;
    Cliente beto;

    @TempDir
    Path pasta;

    @BeforeAll
    static void ligar() {
        arena = Servidores.spring(new Class<?>[] {ComPlacarDeTeste.class});
    }

    @AfterAll
    static void desligar() {
        arena.close();
    }

    @AfterEach
    void consertar() {
        ComPlacarDeTeste.PLACAR.falhar = false;
    }

    @Test
    void falhaNoPlacarDesfazOLance() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        ComPlacarDeTeste.PLACAR.falhar = true;
        var r = Partidas.damas(ana, id, 1, "23-19");
        assertTrue(r.status() >= 500, "o placar falhou, o lance não pode dar certo: " + r);
        assertEquals(0, ana.get("/api/v1/partidas/" + id + "/lances").json().size(), "o lance ficou sem placar");
        assertEquals(0, ana.get("/api/v1/partidas/" + id).json().get("numero").asInt());
        assertEquals(0, ana.get("/api/v1/partidas/" + id).json().get("estado").get("vez").asInt(), "a vez mudou mesmo assim");
        ComPlacarDeTeste.PLACAR.falhar = false;
        jogar(ana, id, 1, "23-19");
    }

    @Test
    void nenhumLanceSemPlacar() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        Cliente[] quem = {ana, beto, ana, beto};
        for (int i = 0; i < 4; i++) jogar(quem[i], id, i + 1, ABERTURA_COM_CAPTURA_DUPLA[i]);
        assertEquals(4, ComPlacarDeTeste.PLACAR.lances(UUID.fromString(id)));
        assertEquals(4, ana.get("/api/v1/partidas/" + id + "/lances").json().size());
    }

    @Test
    void depoisDaFalhaAVezContinuaComQuemFalhou() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.damas(ana, beto);
        jogar(ana, id, 1, "23-19");
        ComPlacarDeTeste.PLACAR.falhar = true;
        assertTrue(Partidas.damas(beto, id, 2, "9-14").status() >= 500);
        ComPlacarDeTeste.PLACAR.falhar = false;
        Resposta r = Partidas.damas(ana, id, 2, "22-18");
        Partidas.confereProblema(r, 409);
        assertEquals("/erros/fora-da-vez", r.texto("type"), "o lance do beto não ficou: a vez ainda é dele");
        jogar(beto, id, 2, "9-14");
        assertEquals(2, ana.get("/api/v1/partidas/" + id + "/lances").json().size());
    }

    @Test
    void oLanceQueFalhouNaoEstaNoBancoDepoisDoReinicio() {
        String banco = "spring.datasource.url=jdbc:h2:file:" + pasta.resolve("arena") + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        String id;
        try (var outra = Servidores.spring(new Class<?>[] {ComPlacarDeTeste.class}, banco)) {
            ana = Cliente.jogador(outra.url(), "ana");
            beto = Cliente.jogador(outra.url(), "beto");
            id = Partidas.damas(ana, beto);
            jogar(ana, id, 1, "23-19");
            ComPlacarDeTeste.PLACAR.falhar = true;
            assertTrue(Partidas.damas(beto, id, 2, "9-14").status() >= 500);
            ComPlacarDeTeste.PLACAR.falhar = false;
        }
        try (var outra = Servidores.spring(new Class<?>[] {ComPlacarDeTeste.class}, banco)) {
            Cliente ana2 = Cliente.deNovo(outra.url(), ana);
            Cliente beto2 = Cliente.deNovo(outra.url(), beto);
            assertEquals(1, ana2.get("/api/v1/partidas/" + id + "/lances").json().size(),
                    "o banco guardou o lance que o placar recusou");
            jogar(beto2, id, 2, "9-14");
        }
    }

    @Test
    void oLanceQueTerminaAPartidaVoltaInteiro() {
        ana = Cliente.jogador(arena.url(), "ana");
        beto = Cliente.jogador(arena.url(), "beto");
        String id = Partidas.xadrez(ana, beto);
        String[][] pastor = {{"f2", "f3"}, {"e7", "e5"}, {"g2", "g4"}};
        Cliente[] quem = {ana, beto, ana};
        for (int i = 0; i < 3; i++) assertEquals(201, xadrez(quem[i], id, i + 1, pastor[i][0], pastor[i][1]).status());
        ComPlacarDeTeste.PLACAR.falhar = true;
        assertTrue(xadrez(beto, id, 4, "d8", "h4").status() >= 500, "o mate não pode valer sem o placar");
        ComPlacarDeTeste.PLACAR.falhar = false;
        assertFalse(ana.get("/api/v1/partidas/" + id).json().get("situacao").get("terminou").asBoolean(),
                "a partida terminou sem o lance que a terminou");
        YearMonth mes = YearMonth.now(ZoneId.of("America/Sao_Paulo"));
        assertFalse(arena.bean(RankingDoMes.class).vencedores("xadrez", mes).contains(new Vencedor(beto.apelido(), 1)),
                "a vitória ficou sem o lance que a deu");
        assertEquals(201, xadrez(beto, id, 4, "d8", "h4").status());
        assertTrue(ana.get("/api/v1/partidas/" + id).json().get("situacao").get("terminou").asBoolean());
        assertTrue(arena.bean(RankingDoMes.class).vencedores("xadrez", mes).contains(new Vencedor(beto.apelido(), 1)));
    }

    static Resposta xadrez(Cliente quem, String id, int numero, String de, String para) {
        return quem.post("/api/v1/partidas/" + id + "/lances",
                "{\"numero\":" + numero + ",\"lance\":{\"jogo\":\"xadrez\",\"de\":\"" + de + "\",\"para\":\"" + para + "\"}}");
    }
}
