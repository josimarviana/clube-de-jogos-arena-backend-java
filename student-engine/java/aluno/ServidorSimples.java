package aluno;

import java.time.Duration;

/**
 * Caps. 1 a 3: a Arena sem framework nenhum, só com o servidor HTTP que vem no JDK.
 * Do cap. 4 em diante quem atende é o {@link ArenaApplication}.
 */
public final class ServidorSimples {

    private ServidorSimples() {}

    /**
     * Liga o servidor na porta pedida (0 escolhe uma porta livre) e já deixa a partida "1"
     * de damas aberta. {@code espera} é quanto o GET de eventos segura o pedido (cap. 3).
     */
    public static ServidorSimples iniciar(int porta, Duration espera) {
        throw new UnsupportedOperationException("cap. 1: escreva aqui");
    }

    /** A porta em que o servidor ficou escutando. */
    public int porta() {
        throw new UnsupportedOperationException("cap. 1: escreva aqui");
    }

    /** Desliga o servidor. */
    public void parar() {
        throw new UnsupportedOperationException("cap. 1: escreva aqui");
    }
}
