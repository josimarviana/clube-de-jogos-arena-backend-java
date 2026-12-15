package apoio;

/**
 * Uma Arena em Spring ligada uma vez para uma classe de testes inteira (ligar o Spring leva alguns segundos).
 * close() não desliga; quem desliga é desligarDeVez(), no @AfterAll.
 */
public final class ArenaCompartilhada {

    private Servidores.Ligado ligado;

    public synchronized Servidores.Ligado ligado() {
        if (ligado == null) ligado = Servidores.spring();
        return ligado;
    }

    /** Um Servidor que aponta para a Arena compartilhada e não a desliga ao fim de cada teste. */
    public Servidor emprestada() {
        Servidores.Ligado l = ligado();
        return new Servidor() {
            public String url() {
                return l.url();
            }

            public void close() {
                // fica ligada para o próximo teste
            }
        };
    }

    public synchronized void desligarDeVez() {
        if (ligado != null) ligado.close();
        ligado = null;
    }
}
