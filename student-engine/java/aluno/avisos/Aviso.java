package aluno.avisos;

import java.util.UUID;

/** Cap. 28: um aviso para um jogador. O id é a chave contra repetição: o mesmo id só é entregue uma vez. */
public record Aviso(String id, String apelido, String tipo, UUID partida, String texto) {}
