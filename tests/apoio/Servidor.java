package apoio;

/** Uma Arena ligada para um teste: o endereço e o jeito de desligar. */
public interface Servidor extends AutoCloseable {
    String url();

    @Override
    void close();
}
