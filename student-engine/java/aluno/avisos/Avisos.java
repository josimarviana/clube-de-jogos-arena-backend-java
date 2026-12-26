package aluno.avisos;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Cap. 28: avisos por uma fila no banco (o padrão "caixa de saída"). O lance só grava a linha do aviso,
 * na mesma transação; um trabalhador separado (@Scheduled, a cada 200 ms) entrega o que está pendente
 * com o Carteiro, em outros fios. Assim o carteiro lento não atrasa o lance, e se o lance não ficar, o aviso também não fica.
 *
 * O que o capítulo pede:
 *  - torne esta classe um @Service e faça ela ouvir a abertura, os lances e o fim das partidas (as suas interfaces AoAndar e AoTerminar);
 *  - "comecou" para cada pessoa da mesa quando a partida abre;
 *  - "sua-vez" para quem ficou com a vez depois de um lance; "fim" para cada pessoa da mesa; o computador não recebe;
 *  - o id do aviso é a chave contra repetição: o mesmo id só entra na fila uma vez, nem depois de entregue;
 *  - se o Carteiro lançar exceção, o aviso fica na fila e é tentado de novo, esperando mais a cada falha (até 30 s);
 *  - o trabalhador não espera pelo Carteiro: os @Scheduled(fixedDelay) dividem um fio com os relógios, a fila e os torneios;
 *  - reserve o aviso antes de entregar, com prazo: duas Arenas no mesmo banco não entregam o mesmo aviso, e a queda de uma não o prende;
 *  - crie a tabela da fila numa migração nova do Flyway.
 * Enquanto você não escreve, o resto da Arena funciona sem avisos.
 */
public class Avisos {

    public Avisos(JdbcClient jdbc, Carteiro carteiro) {
    }

    /** Põe o aviso na fila. Devolve false se um aviso com o mesmo id já estava lá (e não põe de novo). */
    public boolean publicar(Aviso a) {
        throw new UnsupportedOperationException("cap. 28: escreva aqui");
    }

    /** Entrega o que está pendente e cuja hora de tentar já chegou. */
    public void entregarPendentes() {
        throw new UnsupportedOperationException("cap. 28: escreva aqui");
    }
}
