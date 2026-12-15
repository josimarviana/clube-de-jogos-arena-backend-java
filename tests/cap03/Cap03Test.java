package cap03;

import apoio.Servidor;
import apoio.Servidores;

class Cap03Test extends TestesDoCap03 {
    @Override
    protected Servidor ligar() {
        return Servidores.simples();
    }
}
