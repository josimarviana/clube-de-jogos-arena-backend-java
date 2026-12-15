package apoio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Atalhos para abrir partidas e jogar lances nos testes. */
public final class Partidas {

    private Partidas() {
    }

    /**
     * Abre uma partida de damas entre dois jogadores e devolve o id.
     * Nos caps. 1 e 2 a Arena ainda não abre partidas: ela já começa com a partida "1".
     */
    public static String damas(Cliente brancas, Cliente pretas) {
        return abrir(brancas, "{\"jogo\":\"damas\",\"adversarios\":[\"" + pretas.apelido() + "\"]}");
    }

    public static String xadrez(Cliente brancas, Cliente pretas) {
        return abrir(brancas, "{\"jogo\":\"xadrez\",\"adversarios\":[\"" + pretas.apelido() + "\"]}");
    }

    /** Uma partida de damas contra o computador da Arena. */
    public static String contraComputador(Cliente c) {
        return abrir(c, "{\"jogo\":\"damas\"}");
    }

    public static String abrir(Cliente quem, String pedido) {
        Resposta r = quem.post("/api/v1/partidas", pedido);
        if (r.status() == 404 || r.status() == 405) return "1";
        assertEquals(201, r.status(), () -> "abrir partida: " + r);
        return r.texto("id");
    }

    /** Joga um lance de damas ("22-18" ou "14x23x16") com o número dado e devolve a resposta. */
    public static Resposta damas(Cliente quem, String id, int numero, String lance) {
        return quem.post("/api/v1/partidas/" + id + "/lances", "{\"numero\":" + numero + ",\"lance\":" + lanceDeDamas(lance) + "}");
    }

    /** Joga e exige 201. */
    public static Resposta jogar(Cliente quem, String id, int numero, String lance) {
        Resposta r = damas(quem, id, numero, lance);
        assertEquals(201, r.status(), () -> "lance " + numero + " " + lance + ": " + r);
        return r;
    }

    /** "22-18" vira {"jogo":"damas","de":22,"para":18}; "14x23x16" vira de 14 para 16 parando em 23. */
    public static String lanceDeDamas(String texto) {
        String[] casas = texto.split("[-x]");
        StringBuilder paradas = new StringBuilder();
        for (int i = 1; i < casas.length - 1; i++) paradas.append(paradas.isEmpty() ? "" : ",").append(casas[i]);
        return "{\"jogo\":\"damas\",\"de\":" + casas[0] + ",\"para\":" + casas[casas.length - 1]
                + (paradas.isEmpty() ? "" : ",\"paradas\":[" + paradas + "]") + "}";
    }

    /** A abertura que chega numa captura dupla das pretas: 23-19, 9-14, 22-18 e então 14x23x16. */
    public static final String[] ABERTURA_COM_CAPTURA_DUPLA = {"23-19", "9-14", "22-18", "14x23x16"};

    public static void confereProblema(Resposta r, int status) {
        assertEquals(status, r.status(), () -> "esperava " + status + ": " + r);
        assertTrue(r.json() != null && r.json().has("type") && r.json().has("title"),
                () -> "o erro deve vir no formato ProblemDetail (type, title, status): " + r);
    }
}
