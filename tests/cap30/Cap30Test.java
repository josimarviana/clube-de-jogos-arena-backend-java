package cap30;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * Cap. 30: integração contínua com o GitHub Actions. O fluxo da Arena fica em .github/workflows/arena.yml: a cada
 * pull request e a cada push no main, os testes; no main, se eles passam, a imagem, com o commit no nome.
 * O testes.yml que veio com o repositório é outro: ele espera pelos capítulos que ainda faltam.
 * Estes testes leem os arquivos. A regra que barra o vermelho se liga no GitHub, em Settings, e não dá para
 * conferir daqui.
 */
class Cap30Test {

    static final Path RAIZ = Path.of(System.getProperty("arena.raiz", "."));
    static final Path FLUXOS = RAIZ.resolve(".github/workflows");

    @SuppressWarnings("unchecked")
    static Map<String, Object> mapa(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    static Map<String, Object> fluxo() throws IOException {
        Path p = FLUXOS.resolve("arena.yml");
        assertTrue(Files.exists(p), "falta o .github/workflows/arena.yml");
        Object y = new Yaml().load(Files.readString(p));
        assertTrue(y instanceof Map, "o arena.yml não abre como YAML: confira os recuos");
        return mapa(y);
    }

    /** O YAML antigo lê a chave on como true (é o "sim" dele); aceitamos as duas. */
    static Object gatilhos(Map<String, Object> y) {
        return y.containsKey("on") ? y.get("on") : ((Map<?, ?>) y).get(Boolean.TRUE);
    }

    static boolean dispara(Map<String, Object> y, String evento) {
        Object on = gatilhos(y);
        if (on instanceof String s) return s.equals(evento);
        if (on instanceof Collection<?> c) return c.contains(evento);
        return mapa(on).containsKey(evento);
    }

    static Map<String, Map<String, Object>> trabalhos(Map<String, Object> y) {
        Map<String, Map<String, Object>> r = new LinkedHashMap<>();
        mapa(y.get("jobs")).forEach((nome, job) -> r.put(nome, mapa(job)));
        assertFalse(r.isEmpty(), "o fluxo não tem nenhum trabalho em jobs");
        return r;
    }

    static List<Map<String, Object>> passos(Map<String, Object> trabalho) {
        List<Map<String, Object>> r = new ArrayList<>();
        if (trabalho.get("steps") instanceof List<?> l) for (Object p : l) r.add(mapa(p));
        return r;
    }

    static String comando(Map<String, Object> passo) {
        return String.valueOf(passo.getOrDefault("run", ""));
    }

    static boolean rodaTestes(Map<String, Object> passo) {
        return comando(passo).matches("(?s).*(\\bmvnw?\\b[^\\n]*\\b(test|verify)\\b|confere-capitulos\\.sh).*");
    }

    static boolean publica(Map<String, Object> passo) {
        return comando(passo).matches("(?s).*\\bdocker\\b[^\\n]*(\\bpush\\b|--push\\b).*")
                || String.valueOf(passo.get("uses")).startsWith("docker/build-push-action");
    }

    interface Teste { boolean serve(Map<String, Object> passo); }

    /** O nome do trabalho que tem um passo desses. */
    static String oQue(Map<String, Object> y, Teste t, String falta) {
        for (var e : trabalhos(y).entrySet()) if (passos(e.getValue()).stream().anyMatch(t::serve)) return e.getKey();
        return fail(falta);
    }

    static String testes(Map<String, Object> y) {
        return oQue(y, Cap30Test::rodaTestes, "nenhum trabalho do arena.yml roda os testes");
    }

    static String imagem(Map<String, Object> y) {
        return oQue(y, Cap30Test::publica, "nenhum trabalho do arena.yml publica a imagem (docker push)");
    }

    @Test
    void rodaEmTodoPullRequestENoPushDoMain() throws IOException {
        Map<String, Object> y = fluxo();
        assertTrue(dispara(y, "pull_request"), "o fluxo precisa rodar no pull_request, antes de juntar");
        assertTrue(dispara(y, "push"), "o fluxo precisa rodar no push, depois de juntar");
        Object ramos = mapa(mapa(gatilhos(y)).get("push")).get("branches");
        assertTrue(ramos == null || String.valueOf(ramos).contains("main"), "o push no main fica de fora: " + ramos);
        for (String e : List.of("push", "pull_request")) {
            Map<String, Object> filtros = mapa(mapa(gatilhos(y)).get(e));
            assertFalse(filtros.containsKey("paths") || filtros.containsKey("paths-ignore"),
                    "com filtro de arquivos, há mudança que ninguém testa, e a verificação obrigatória fica esperando");
        }
    }

    @Test
    void osTestesRodamNumaMaquinaComOCodigoEOJava21() throws IOException {
        Map<String, Object> y = fluxo();
        List<Map<String, Object>> passos = passos(trabalhos(y).get(testes(y)));
        int codigo = -1, java = -1, teste = -1;
        for (int i = 0; i < passos.size(); i++) {
            String uses = String.valueOf(passos.get(i).get("uses"));
            if (uses.startsWith("actions/checkout@")) codigo = i;
            if (uses.startsWith("actions/setup-java@")
                    && "21".equals(String.valueOf(mapa(passos.get(i).get("with")).get("java-version")))) java = i;
            if (teste < 0 && rodaTestes(passos.get(i))) teste = i;
        }
        assertTrue(codigo >= 0 && codigo < teste, "a máquina começa vazia: baixe o código (actions/checkout) antes dos testes");
        assertTrue(java >= 0 && java < teste, "o actions/setup-java com java-version '21' vem antes dos testes");
    }

    @Test
    void umTesteQuebradoDeixaOFluxoVermelho() throws IOException {
        Map<String, Object> y = fluxo();
        Map<String, Object> t = trabalhos(y).get(testes(y));
        assertFalse(t.containsKey("continue-on-error"), "continue-on-error no trabalho esconde o vermelho");
        for (Map<String, Object> p : passos(t)) {
            if (!rodaTestes(p)) continue;
            String c = comando(p);
            assertFalse(p.containsKey("continue-on-error"), "continue-on-error no passo dos testes esconde o vermelho");
            assertFalse(c.matches("(?s).*(failure\\.ignore|\\|\\||skipTests|maven\\.test\\.skip|set \\+e|\\bexit 0|;\\s*true).*"),
                    "este comando ignora ou pula os testes: " + c);
        }
    }

    @Test
    void oNomeDoTrabalhoNaoSeRepeteEmOutroFluxo() throws IOException {
        String testes = testes(fluxo());
        try (Stream<Path> arquivos = Files.list(FLUXOS)) {
            for (Path p : arquivos.filter(a -> a.toString().matches(".*\\.ya?ml$") && !a.endsWith("arena.yml")).toList())
                assertFalse(trabalhos(mapa(new Yaml().load(Files.readString(p)))).containsKey(testes),
                        "a regra do GitHub escolhe o trabalho pelo nome, e " + p.getFileName() + " também tem um " + testes);
        }
    }

    @Test
    void aImagemEsperaPelosTestes() throws IOException {
        Map<String, Object> y = fluxo();
        String testes = testes(y), imagem = imagem(y);
        if (testes.equals(imagem)) {      // tudo num trabalho só também serve, se os testes vêm antes
            List<Map<String, Object>> p = passos(trabalhos(y).get(testes));
            int t = 0, i = 0;
            while (!rodaTestes(p.get(t))) t++;
            while (!publica(p.get(i))) i++;
            assertTrue(t < i, "os testes vêm antes de publicar a imagem");
        } else {
            Set<String> antes = new HashSet<>();
            List<String> fila = new ArrayList<>(List.of(imagem));
            while (!fila.isEmpty()) {
                Object needs = trabalhos(y).getOrDefault(fila.remove(0), Map.of()).get("needs");
                List<?> l = needs instanceof List<?> n ? n : needs == null ? List.of() : List.of(needs);
                for (Object n : l) if (antes.add(String.valueOf(n))) fila.add(String.valueOf(n));
            }
            assertTrue(antes.contains(testes), "sem needs: " + testes + ", os dois trabalhos correm ao mesmo tempo");
        }
        assertFalse(String.valueOf(trabalhos(y).get(imagem).get("if")).matches(".*(always|failure|cancelled)\\(\\).*"),
                "com always(), a imagem sai mesmo com os testes vermelhos");
    }

    @Test
    void oPullRequestNaoPublicaImagem() throws IOException {
        Map<String, Object> y = fluxo();
        Map<String, Object> t = trabalhos(y).get(imagem(y));
        String quando = String.valueOf(t.get("if"));
        for (Map<String, Object> p : passos(t)) if (publica(p)) quando += " " + p.get("if");
        assertTrue(quando.matches(".*(event_name\\s*==\\s*'push'|event_name\\s*!=\\s*'pull_request'|refs/heads/main|ref_name\\s*==\\s*'main').*"),
                "a imagem é só do que já está no main: falta o if. Está assim: " + quando);
    }

    @Test
    void aImagemLevaOCommitNoNome() throws IOException {
        Map<String, Object> y = fluxo();
        String tudo = String.valueOf(trabalhos(y).get(imagem(y)));
        assertTrue(tudo.matches("(?s).*(GITHUB_SHA|github\\.sha).*"), "o nome da imagem diz de que commit ela saiu");
    }

    @Test
    void cadaTrabalhoSoTemAPermissaoDeQuePrecisa() throws IOException {
        Map<String, Object> y = fluxo();
        assertTrue(y.get("permissions") instanceof Map, "escreva permissions no alto do fluxo: contents: read");
        assertFalse(mapa(y.get("permissions")).containsValue("write"), "no alto do fluxo, só leitura");
        String imagem = imagem(y);
        for (var e : trabalhos(y).entrySet()) {
            Object p = e.getValue().get("permissions");
            assertFalse("write-all".equals(p), e.getKey() + " pode tudo");
            if (!e.getKey().equals(imagem))
                assertFalse(mapa(p).containsValue("write"), e.getKey() + " não escreve nada, e tem permissão de escrita");
        }
        if (String.valueOf(trabalhos(y).get(imagem)).contains("ghcr.io"))
            assertEquals("write", mapa(trabalhos(y).get(imagem).get("permissions")).get("packages"),
                    "quem publica no ghcr.io precisa de packages: write");
    }

    @Test
    void todoTrabalhoTemPrazo() throws IOException {
        for (var e : trabalhos(fluxo()).entrySet()) {
            Object prazo = e.getValue().get("timeout-minutes");
            assertTrue(prazo instanceof Integer n && n <= 60,
                    e.getKey() + " sem timeout-minutes: um teste parado segura a máquina por seis horas");
        }
    }

    @Test
    void todaAcaoTemVersao() throws IOException {
        for (var e : trabalhos(fluxo()).entrySet())
            for (Map<String, Object> p : passos(e.getValue())) {
                if (!p.containsKey("uses")) continue;
                String uses = String.valueOf(p.get("uses"));
                assertTrue(uses.startsWith("./") || uses.matches(".+@(v?\\d.*|[0-9a-f]{40})"),
                        "sem versão fixa, a ação muda sozinha um dia: " + uses);
            }
    }

    @Test
    void nenhumFluxoTemSegredoEscrito() throws IOException {
        fluxo();
        Pattern escrito = Pattern.compile("(?i)(segredo|senha|password|token|secret)[\\w-]*\\s*[:=]\\s*['\"]?([^\\s'\"]{8,})");
        try (Stream<Path> arquivos = Files.list(FLUXOS)) {
            for (Path p : arquivos.filter(a -> a.toString().matches(".*\\.ya?ml$")).toList())
                for (String l : Files.readAllLines(p)) {
                    Matcher m = escrito.matcher(l);
                    if (!l.strip().startsWith("#") && m.find() && !m.group(2).startsWith("$"))
                        fail(p.getFileName() + " tem um segredo escrito; use ${{ secrets.NOME }}: " + l.strip());
                }
        }
    }

    @Test
    void aEscolaEscolheAVersaoPeloEnv() throws IOException {
        Path p = RAIZ.resolve("compose.yaml");
        assertTrue(Files.exists(p), "falta o compose.yaml do cap. 29");
        Map<String, Object> arena = mapa(mapa(mapa(new Yaml().load(Files.readString(p))).get("services")).get("arena"));
        Object imagem = arena.get("image");
        assertNotNull(imagem, "o serviço arena precisa de image, para usar a imagem que o fluxo publicou");
        assertTrue(String.valueOf(imagem).contains("${"), "a versão vem do .env, para dar para voltar: " + imagem);
        assertNotNull(arena.get("build"), "o build do cap. 29 continua, para quem monta em casa");
    }
}
