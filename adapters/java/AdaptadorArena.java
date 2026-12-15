import contrato.Cor;
import contrato.FabricaDeMotor;
import contrato.Jogador;
import contrato.Lance;
import contrato.LanceIlegalException;
import contrato.Motor;
import contrato.Posicao;
import contrato.TipoPeca;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.ServiceLoader;

/**
 * Liga o seu motor de xadrez (livro 2) à Arena do Córrego Rico. Programa pronto: não precisa mudar nada.
 * Usa só o contrato: acha o seu motor pela FabricaDeMotor (ServiceLoader) e conversa com a Arena por HTTP.
 *
 * Rodar, na raiz do repositório clube-de-jogos-xadrez-java, depois de mvn compile:
 *   java -cp target/classes adapters/AdaptadorArena.java APELIDO SENHA computador
 *   java -cp target/classes adapters/AdaptadorArena.java APELIDO SENHA fila
 *   java -cp target/classes adapters/AdaptadorArena.java APELIDO SENHA desafiar OUTRO
 *   java -cp target/classes adapters/AdaptadorArena.java APELIDO SENHA partida ID
 * Opções: --jogador aluno.MeuJogador faz o seu Jogador escolher; --sorteio sorteia um lance legal.
 * Sem opção, você digita o lance ("Cf3", "e2e4", "O-O"). O endereço vem de ARENA_URL (padrão http://localhost:8080).
 */
public class AdaptadorArena {

    // ------------------------------------------------------------ JSON pequeno, só com o JDK

    static Object lerJson(String s) {
        int[] i = {0};
        Object v = valor(s, i);
        return v;
    }

    private static void espacos(String s, int[] i) {
        while (i[0] < s.length() && Character.isWhitespace(s.charAt(i[0]))) i[0]++;
    }

    private static Object valor(String s, int[] i) {
        espacos(s, i);
        char c = s.charAt(i[0]);
        if (c == '{') {
            Map<String, Object> m = new LinkedHashMap<>();
            i[0]++;
            espacos(s, i);
            if (s.charAt(i[0]) == '}') { i[0]++; return m; }
            while (true) {
                espacos(s, i);
                String chave = texto(s, i);
                espacos(s, i);
                i[0]++; // ':'
                m.put(chave, valor(s, i));
                espacos(s, i);
                if (s.charAt(i[0]++) == '}') return m;
            }
        }
        if (c == '[') {
            List<Object> l = new ArrayList<>();
            i[0]++;
            espacos(s, i);
            if (s.charAt(i[0]) == ']') { i[0]++; return l; }
            while (true) {
                l.add(valor(s, i));
                espacos(s, i);
                if (s.charAt(i[0]++) == ']') return l;
            }
        }
        if (c == '"') return texto(s, i);
        if (s.startsWith("true", i[0])) { i[0] += 4; return true; }
        if (s.startsWith("false", i[0])) { i[0] += 5; return false; }
        if (s.startsWith("null", i[0])) { i[0] += 4; return null; }
        int ini = i[0];
        while (i[0] < s.length() && "-+.eE0123456789".indexOf(s.charAt(i[0])) >= 0) i[0]++;
        return Double.parseDouble(s.substring(ini, i[0]));
    }

    private static String texto(String s, int[] i) {
        StringBuilder b = new StringBuilder();
        i[0]++;
        while (s.charAt(i[0]) != '"') {
            char c = s.charAt(i[0]++);
            if (c == '\\') {
                char e = s.charAt(i[0]++);
                switch (e) {
                    case 'n' -> b.append('\n');
                    case 't' -> b.append('\t');
                    case 'u' -> { b.append((char) Integer.parseInt(s.substring(i[0], i[0] + 4), 16)); i[0] += 4; }
                    default -> b.append(e);
                }
            } else b.append(c);
        }
        i[0]++;
        return b.toString();
    }

    @SuppressWarnings("unchecked")
    static Object em(Object json, String... caminho) {
        Object v = json;
        for (String p : caminho) v = v instanceof Map<?, ?> m ? ((Map<String, Object>) m).get(p) : null;
        return v;
    }

    static int inteiro(Object v) {
        return v instanceof Double d ? d.intValue() : -1;
    }

    static String aspas(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    // ------------------------------------------------------------ lances: contrato <-> Arena

    static String paraJson(Lance l) {
        String r = "{\"jogo\":\"xadrez\",\"de\":\"" + l.origem() + "\",\"para\":\"" + l.destino() + "\"";
        if (l.promocao() != null) r += ",\"promocao\":\"" + l.promocao().getLetra() + "\"";
        return r + "}";
    }

    static Lance deJson(Object j) {
        String promocao = (String) em(j, "promocao");
        TipoPeca tipo = null;
        if (promocao != null) for (TipoPeca t : TipoPeca.values()) if (t.getLetra().equals(promocao)) tipo = t;
        return new Lance(Posicao.de((String) em(j, "de")), Posicao.de((String) em(j, "para")), tipo);
    }

    // ------------------------------------------------------------ conversa com a Arena

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String url;
    private String token;

    AdaptadorArena(String url) {
        this.url = url;
    }

    HttpResponse<String> pedir(String metodo, String caminho, String corpo) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url + caminho)).timeout(Duration.ofSeconds(40));
        if (token != null) b.header("Authorization", "Bearer " + token);
        if (corpo != null) b.header("Content-Type", "application/json");
        b.method(metodo, corpo == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(corpo, StandardCharsets.UTF_8));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    Object exigir(HttpResponse<String> r, String oQue) {
        if (r.statusCode() >= 300) {
            Object e = r.body().isBlank() ? null : lerJson(r.body());
            throw new IllegalStateException("A Arena recusou (" + oQue + ", " + r.statusCode() + "): " + em(e, "detail"));
        }
        return r.body().isBlank() ? null : lerJson(r.body());
    }

    // ------------------------------------------------------------ a partida

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("Uso: AdaptadorArena APELIDO SENHA (computador | fila | desafiar OUTRO | partida ID)"
                    + " [--jogador classe | --sorteio]");
            System.exit(2);
        }
        String url = System.getenv().getOrDefault("ARENA_URL", "http://localhost:8080");
        AdaptadorArena a = new AdaptadorArena(url);
        try {
            a.jogar(args);
        } catch (IllegalStateException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
    }

    @SuppressWarnings("unchecked")
    void jogar(String[] args) throws Exception {
        String apelido = args[0], senha = args[1], modo = args[2];
        String alvo = args.length > 3 && !args[3].startsWith("--") ? args[3] : null;
        Jogador jogador = null;
        boolean sorteio = false;
        for (int i = 3; i < args.length; i++) {
            if (args[i].equals("--sorteio")) sorteio = true;
            if (args[i].equals("--jogador") && i + 1 < args.length)
                jogador = (Jogador) Class.forName(args[i + 1]).getDeclaredConstructor().newInstance();
        }

        FabricaDeMotor fabrica = ServiceLoader.load(FabricaDeMotor.class).findFirst()
                .orElseThrow(() -> new IllegalStateException("Não achei o seu motor: falta o arquivo "
                        + "META-INF/services/contrato.FabricaDeMotor no classpath."));

        // 1. Entrar
        token = (String) em(exigir(pedir("POST", "/api/v1/sessoes",
                "{\"apelido\":" + aspas(apelido) + ",\"senha\":" + aspas(senha) + "}"), "entrada"), "token");
        System.out.println("Entrou na Arena como " + apelido + ", com o motor " + fabrica.getNome() + ".");

        // 2. Achar a partida
        String id = switch (modo) {
            case "computador" -> (String) em(exigir(pedir("POST", "/api/v1/partidas", "{\"jogo\":\"xadrez\"}"), "nova partida"), "id");
            case "desafiar" -> (String) em(exigir(pedir("POST", "/api/v1/partidas",
                    "{\"jogo\":\"xadrez\",\"adversarios\":[" + aspas(alvo) + "]}"), "desafio"), "id");
            case "partida" -> alvo;
            case "fila" -> esperarNaFila();
            default -> throw new IllegalStateException("Modo desconhecido: " + modo);
        };
        System.out.println("Partida " + id);

        // 3. Acertar o seu motor com o que já foi jogado
        Object partida = exigir(pedir("GET", "/api/v1/partidas/" + id, null), "partida");
        if (em(partida, "meuAssento") == null) throw new IllegalStateException("Você não joga esta partida.");
        Cor minhaCor = inteiro(em(partida, "meuAssento")) == 0 ? Cor.BRANCAS : Cor.PRETAS;
        int depois = inteiro(em(partida, "ultimoEvento"));
        System.out.println("Você joga com as " + minhaCor.name().toLowerCase() + ".");
        Motor motor = fabrica.novaPartida();
        for (Object lj : (List<Object>) exigir(pedir("GET", "/api/v1/partidas/" + id + "/lances", null), "lances"))
            aplicar(motor, em(lj, "lance"));
        boolean terminou = Boolean.TRUE.equals(em(partida, "situacao", "terminou"));

        // 4. Jogar até o fim
        BufferedReader teclado = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        Random sorte = new Random();
        while (!terminou) {
            if (motor.getSituacao() == contrato.Situacao.EM_ANDAMENTO && motor.getVez() == minhaCor) {
                Lance l = jogador != null ? jogador.escolherLance(motor.copiar())
                        : sorteio ? motor.lancesLegais().get(sorte.nextInt(motor.lancesLegais().size()))
                        : perguntar(motor, teclado);
                if (l == null) {
                    exigir(pedir("POST", "/api/v1/partidas/" + id + "/abandono", null), "abandono");
                    System.out.println("Você abandonou a partida.");
                    return;
                }
                String notacao = motor.notacao(l);
                String corpo = "{\"numero\":" + (motor.getHistorico().size() + 1) + ",\"lance\":" + paraJson(l) + "}";
                HttpResponse<String> r = pedir("POST", "/api/v1/partidas/" + id + "/lances", corpo);
                if (r.statusCode() == 422) {
                    Object e = lerJson(r.body());
                    System.out.println("\nA Arena recusou " + notacao + ", que o seu motor achou legal.");
                    System.out.println("  Lances legais pelo seu motor: "
                            + String.join("  ", motor.lancesLegais().stream().map(motor::notacao).toList()));
                    System.out.println("  Lances legais pela Arena:     "
                            + String.join("  ", ((List<Object>) em(e, "lancesLegais")).stream().map(x -> (String) em(x, "texto")).toList()));
                    System.out.println("O seu motor tem um erro de regra. Confira os testes da aula.");
                    System.exit(1);
                }
                exigir(r, "lance");
                motor.jogar(l);
                System.out.println("Você jogou " + notacao + ".");
                continue;
            }
            for (Object e : (List<Object>) exigir(pedir("GET", "/api/v1/partidas/" + id + "/eventos?depois=" + depois, null), "eventos")) {
                depois = inteiro(em(e, "numero"));
                switch ((String) em(e, "tipo")) {
                    case "lance" -> {
                        if (inteiro(em(e, "lance", "numero")) <= motor.getHistorico().size()) continue;
                        String texto = (String) em(e, "lance", "lance", "texto");
                        aplicar(motor, em(e, "lance", "lance"));
                        System.out.println("O adversário jogou " + texto + ".");
                    }
                    case "empate-proposto" -> System.out.println("O adversário propôs empate.");
                    case "fim" -> {
                        terminou = true;
                        List<Object> vencedores = (List<Object>) em(e, "situacao", "vencedores");
                        String motivo = (String) em(e, "situacao", "motivo");
                        if (vencedores == null || vencedores.isEmpty()) System.out.println("Fim: empate (" + motivo + ").");
                        else {
                            boolean ganhei = (inteiro(vencedores.get(0)) == 0) == (minhaCor == Cor.BRANCAS);
                            System.out.println("Fim: " + (ganhei ? "você venceu" : "você perdeu") + " (" + motivo + ").");
                        }
                    }
                    default -> { }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    String esperarNaFila() throws Exception {
        int depois = inteiro(em(exigir(pedir("POST", "/api/v1/fila", "{\"jogo\":\"xadrez\"}"), "fila"), "ultimoEvento"));
        System.out.println("Na fila. Esperando um adversário...");
        while (true) {
            for (Object e : (List<Object>) exigir(pedir("GET", "/api/v1/fila/eventos?depois=" + depois, null), "fila")) {
                depois = inteiro(em(e, "numero"));
                if ("partida-criada".equals(em(e, "tipo"))) return (String) em(e, "partida");
            }
        }
    }

    static void aplicar(Motor motor, Object lanceJson) {
        Lance l = deJson(lanceJson);
        try {
            motor.jogar(l);
        } catch (LanceIlegalException e) {
            throw new IllegalStateException("O seu motor não aceitou " + em(lanceJson, "texto")
                    + ", que a Arena aceitou. Confira as regras do seu motor.");
        }
    }

    static Lance perguntar(Motor motor, BufferedReader teclado) throws Exception {
        System.out.println("\nPosição: " + motor.paraFen());
        System.out.println("Lances legais (pelo seu motor): "
                + String.join("  ", motor.lancesLegais().stream().map(motor::notacao).toList()));
        while (true) {
            System.out.print("Seu lance (ou 'desisto'): ");
            String texto = teclado.readLine();
            if (texto == null || texto.equals("desisto")) return null;
            try {
                return motor.lanceDaNotacao(texto.trim());
            } catch (LanceIlegalException e) {
                try {
                    Lance l = Lance.de(texto);
                    if (motor.ehLegal(l)) return l;
                } catch (IllegalArgumentException ignorado) {
                    // segue para a mensagem
                }
                System.out.println("O seu motor não aceita esse lance. Escreva como Cf3, e2e4 ou O-O.");
            }
        }
    }
}
