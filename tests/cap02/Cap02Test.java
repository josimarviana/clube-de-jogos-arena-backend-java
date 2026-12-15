package cap02;

import apoio.Servidor;
import apoio.Servidores;

class Cap02Test extends TestesDoCap02 {
    @Override
    protected Servidor ligar() {
        return Servidores.simples();
    }
}
