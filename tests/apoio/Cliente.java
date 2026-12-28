package apoio;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * Um jogador falando com a Arena pela rede, como o jogo em C++, em Java ou em Python fará.
 *
 * Antes do cap. 17 a Arena não tem senha: quem manda diz quem é no cabeçalho X-Apelido.
 * Do cap. 17 em diante, o cliente cadastra a conta, entra e manda o token (cap. 18).
 * O mesmo teste serve às duas fases: o cliente manda os dois, e cada servidor usa o que conhece.
 */
public final class Cliente {

    public static final String SENHA = "senha-de-teste-1";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private final String base;
    private final String apelido;
    private String token;
    private String escola;

    private Cliente(String base, String apelido) {
        this.base = base.replaceAll("/$", "");
        this.apelido = apelido;
    }

    /** Alguém que não disse quem é. */
    public static Cliente anonimo(String base) {
        return new Cliente(base, null);
    }

    /** Um jogador com conta, cadastrado e com token se a Arena já tiver contas. O apelido ganha um final sorteado. */
    public static Cliente jogador(String base, String nome) {
        String apelido = nome + "_" + UUID.randomUUID().toString().substring(0, 6);
        Cliente c = new Cliente(base, apelido);
        c.entrar();
        return c;
    }

    /** Um jogador que representa uma escola (o torneio entre escolas, cap. 32). */
    public static Cliente jogadorDaEscola(String base, String nome, String escola) {
        String apelido = nome + "_" + UUID.randomUUID().toString().substring(0, 6);
        Cliente c = new Cliente(base, apelido);
        c.escola = escola;
        c.entrar();
        return c;
    }

    /** Um jogador com exatamente este apelido (para os testes de papéis, cap. 19). */
    public static Cliente jogadorComApelidoExato(String base, String apelido) {
        Cliente c = new Cliente(base, apelido);
        c.entrar();
        return c;
    }

    /** O mesmo jogador entrando de novo, talvez noutra Arena ligada no mesmo banco. */
    public static Cliente deNovo(String base, Cliente antigo) {
        Cliente c = new Cliente(base, antigo.apelido);
        c.entrar();
        return c;
    }

    private void entrar() {
        Resposta cadastro = post("/api/v1/jogadores",
                "{\"apelido\":\"" + apelido + "\",\"email\":\"" + apelido + "@clube.test\",\"senha\":\"" + SENHA + "\""
                        + (escola == null ? "" : ",\"escola\":\"" + escola + "\"") + "}");
        if (cadastro.status() == 404 || cadastro.status() == 405) return;   // ainda não há contas
        Resposta sessao = post("/api/v1/sessoes", "{\"apelido\":\"" + apelido + "\",\"senha\":\"" + SENHA + "\"}");
        if (sessao.status() == 200 || sessao.status() == 201) token = sessao.texto("token");
    }

    public String apelido() {
        return apelido;
    }

    public String token() {
        return token;
    }

    /** O código do jogador: o sub do token que a Arena deu (cap. 18). */
    public String codigo() {
        byte[] dados = Base64.getUrlDecoder().decode(token.split("\\.")[1]);
        return JsonMapper.shared().readTree(dados).get("sub").asString();
    }

    /** Troca o token (para testar token de outro jogador ou vencido). */
    public void usarToken(String outro) {
        token = outro;
    }

    public Resposta get(String caminho) {
        return pedir("GET", caminho, null);
    }

    public Resposta post(String caminho, String json) {
        return pedir("POST", caminho, json);
    }

    public Resposta delete(String caminho) {
        return pedir("DELETE", caminho, null);
    }

    public Resposta pedir(String metodo, String caminho, String json) {
        HttpRequest.Builder p = HttpRequest.newBuilder(URI.create(base + caminho))
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json");
        if (apelido != null) p.header("X-Apelido", apelido);
        if (token != null) p.header("Authorization", "Bearer " + token);
        if (json != null) p.header("Content-Type", "application/json").method(metodo, HttpRequest.BodyPublishers.ofString(json));
        else p.method(metodo, HttpRequest.BodyPublishers.noBody());
        try {
            HttpResponse<String> r = HTTP.send(p.build(), HttpResponse.BodyHandlers.ofString());
            return Resposta.de(r.statusCode(), r.body());
        } catch (java.io.IOException e) {
            throw new AssertionError("A Arena não respondeu em " + base + caminho + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
