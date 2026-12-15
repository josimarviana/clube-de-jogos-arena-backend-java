package cap01;

import apoio.Servidor;
import apoio.Servidores;

/** Cap. 1 no servidor do JDK (aluno.ServidorSimples). */
class Cap01Test extends TestesDoCap01 {
    @Override
    protected Servidor ligar() {
        return Servidores.simples();
    }
}
