package cap30;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * Cap. 30: GitHub Actions. O projeto tem em .github/workflows um fluxo que roda a cada push e a cada pull request,
 * com Java 21, e que fica vermelho quando um teste de capítulo feito quebra. Com a regra de proteção do main
 * (pedir o fluxo verde antes do merge), o commit que quebra um teste não chega ao main. A regra se liga no
 * GitHub, em Settings; o que dá para conferir daqui é o fluxo.
 */
class Cap30Test {

    static final Path RAIZ = Path.of(System.getProperty("arena.raiz", "."));

    record Fluxo(String arquivo, String texto, Map<String, Object> yaml) {}

    static List<Fluxo> fluxos() throws IOException {
        Path pasta = RAIZ.resolve(".github/workflows");
        assertTrue(Files.isDirectory(pasta), "falta a pasta .github/workflows na raiz do projeto");
        List<Fluxo> r = new ArrayList<>();
        try (Stream<Path> arquivos = Files.list(pasta)) {
            for (Path p : arquivos.filter(p -> p.toString().matches(".*\\.ya?ml$")).sorted().toList()) {
                String texto = Files.readString(p);
                r.add(new Fluxo(p.getFileName().toString(), texto, new Yaml().load(texto)));
            }
        }
        assertFalse(r.isEmpty(), "nenhum fluxo .yml em .github/workflows");
        return r;
    }

    /** O YAML lê a chave on como true (é o "sim" do YAML antigo); aceitamos as duas. */
    static Object gatilhos(Map<String, Object> y) {
        return y.containsKey("on") ? y.get("on") : y.get(Boolean.TRUE);
    }

    static boolean disparaEm(Map<String, Object> y, String evento) {
        Object on = gatilhos(y);
        if (on instanceof String s) return s.equals(evento);
        if (on instanceof Collection<?> c) return c.contains(evento);
        if (on instanceof Map<?, ?> m) return m.containsKey(evento);
        return false;
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> passos(Map<String, Object> y) {
        List<Map<String, Object>> r = new ArrayList<>();
        Object jobs = y.get("jobs");
        if (!(jobs instanceof Map)) return r;
        for (Object job : ((Map<String, Object>) jobs).values())
            if (job instanceof Map<?, ?> j && j.get("steps") instanceof List<?> steps)
                for (Object s : steps) if (s instanceof Map) r.add((Map<String, Object>) s);
        return r;
    }

    static Fluxo oFluxoDosTestes() throws IOException {
        for (Fluxo f : fluxos())
            if (disparaEm(f.yaml(), "push") && disparaEm(f.yaml(), "pull_request")
                    && passos(f.yaml()).stream().anyMatch(Cap30Test::rodaTestes)) return f;
        fail("nenhum fluxo roda os testes no push e no pull_request");
        return null;
    }

    static boolean rodaTestes(Map<String, Object> passo) {
        String run = String.valueOf(passo.getOrDefault("run", ""));
        return run.matches("(?s).*\\bmvnw?\\b.*\\b(test|verify)\\b.*") || run.contains("confere-capitulos.sh");
    }

    @Test
    void haUmFluxoQueRodaOsTestesNoPushENoPullRequest() throws IOException {
        Fluxo f = oFluxoDosTestes();
        assertTrue(f.texto().contains("actions/checkout"), f.arquivo() + " precisa baixar o código (actions/checkout)");
    }

    @Test
    void oFluxoUsaOJava21() throws IOException {
        Fluxo f = oFluxoDosTestes();
        boolean java21 = false;
        for (Map<String, Object> p : passos(f.yaml()))
            if (String.valueOf(p.get("uses")).startsWith("actions/setup-java") && p.get("with") instanceof Map<?, ?> w)
                java21 |= String.valueOf(w.get("java-version")).equals("21");
        assertTrue(java21, "o fluxo precisa do actions/setup-java com java-version 21");
    }

    @Test
    void umTesteQueQuebraDeixaOFluxoVermelho() throws IOException {
        Fluxo f = oFluxoDosTestes();
        boolean algumPassoFalha = false;
        for (Map<String, Object> p : passos(f.yaml())) {
            if (!rodaTestes(p)) continue;
            String run = String.valueOf(p.get("run"));
            boolean ignora = run.contains("failure.ignore=true") || run.contains("|| true")
                    || Boolean.TRUE.equals(p.get("continue-on-error"));
            if (!ignora) algumPassoFalha = true;
        }
        assertTrue(algumPassoFalha, "todo passo de teste ignora as falhas: assim nada fica vermelho");
    }

    @Test
    void oFluxoNaoGuardaSegredoNoArquivo() throws IOException {
        for (Fluxo f : fluxos()) {
            for (String linha : f.texto().lines().toList()) {
                String l = linha.strip();
                if (l.startsWith("#")) continue;
                if (l.matches("(?i).*(segredo|senha|password|token)\\s*[:=]\\s*['\"]?[A-Za-z0-9_\\-]{8,}.*") && !l.contains("${{"))
                    fail(f.arquivo() + " tem um segredo escrito; use ${{ secrets.NOME }}: " + l);
            }
        }
    }
}
