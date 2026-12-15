package apoio;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Uma resposta HTTP da Arena: o status, o corpo em texto e o corpo lido como JSON (nulo se não for JSON). */
public record Resposta(int status, String corpo, JsonNode json) {

    static final JsonMapper JSON = JsonMapper.builder().build();

    static Resposta de(int status, String corpo) {
        JsonNode json = null;
        if (corpo != null && !corpo.isBlank()) {
            try {
                json = JSON.readTree(corpo);
            } catch (RuntimeException naoEhJson) {
                // fica nulo; o teste olha o status
            }
        }
        return new Resposta(status, corpo, json);
    }

    /** Um campo de primeiro nível em texto, ou nulo. */
    public String texto(String campo) {
        return json == null || json.get(campo) == null || json.get(campo).isNull() ? null : json.get(campo).asString();
    }

    @Override
    public String toString() {
        return "HTTP " + status + " " + (corpo == null ? "" : corpo);
    }
}
