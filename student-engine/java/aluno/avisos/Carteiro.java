package aluno.avisos;

/**
 * Cap. 28: quem leva o aviso até o jogador (um e-mail, um push no celular). Pode ser lento e pode falhar:
 * por isso ninguém o chama no meio do lance. Se lançar exceção, o aviso volta para a fila e é tentado de novo.
 */
public interface Carteiro {
    void entregar(Aviso aviso) throws Exception;
}
