# Clube de Jogos: a Arena (servidor em Java e Spring)

Repositório do livro **Back-end com Java e Spring: a Arena do Córrego Rico**, da série Clube de Jogos do Córrego Rico, de Josimar Viana Silva. O livro e as aulas estão em <https://cursos.corregorico.com.br>.

A Arena é o servidor onde o clube joga damas, xadrez e baralho pela internet. Você não recebe o servidor pronto. Recebe o contrato, os juízes dos jogos (prontos, como caixa-preta) e os testes de cada capítulo, e escreve a Arena capítulo a capítulo.

## O que tem aqui

| Pasta | O que é |
|---|---|
| `contracts/` | o contrato: a API em `openapi.yaml`, o JSON dos lances e estados em `arena.schema.json` e exemplos em `exemplos/`. Esta pasta é a origem do contrato da série; o `README.md` dela diz a versão e como mudar. Não mude estes arquivos. |
| `student-engine/java/aluno/` | o seu servidor. Vem com o esqueleto: `ServidorSimples` (caps. 1 a 3), `ArenaApplication` (cap. 4 em diante) e as interfaces que os testes usam |
| `student-engine/resources/` | `application.properties` e, a partir do cap. 9, as migrações em `db/migration/` |
| `lib/motores-referencia.jar` | os juízes de damas e xadrez. O seu código só usa o pacote `arena.juiz` (`Juiz`, `PartidaJulgada`, `Lance`, `Estado`, `Situacao`) |
| `adapters/` | os adaptadores dos livros 1 a 3 (C++, Java e Python), que ligam o jogo de cada livro à Arena |
| `tests/capNN/` | os testes JUnit de cada capítulo; `tests/apoio/` tem o cliente HTTP e os atalhos que eles usam |

## Como rodar os testes

Você precisa do JDK 21. O Maven vem junto (`./mvnw`).

```bash
./mvnw test                               # todos os capítulos
./mvnw test -Dtest='cap05.*Test'          # só um capítulo
bash tests/confere-capitulos.sh           # os capítulos listados em capitulos-feitos.txt
```

Os testes falam com a sua Arena pela rede, como um jogador faria. Nos caps. 1 a 3 eles ligam o `ServidorSimples`; do cap. 4 em diante, o `ArenaApplication`, numa porta livre e com banco H2 em memória. O cap. 4 roda de novo os testes dos caps. 1 a 3, agora contra o Spring.

Os testes do cap. 15 usam o PostgreSQL pelo Testcontainers e precisam do Docker ligado. Sem Docker eles são **pulados**, e o Maven termina verde do mesmo jeito: confira o `Skipped` no relatório. Eles têm a etiqueta `banco`, que você também pode usar nos seus:

```bash
./mvnw test -DexcludedGroups=banco        # só os que não pedem Docker
./mvnw test -Dgroups=banco                # só os que usam o PostgreSQL
```

## O que os testes esperam do seu código

- Quem joga se apresenta no cabeçalho `X-Apelido` até o cap. 17. No cap. 18 o token JWT toma o lugar dele.
- Cap. 5: um bean `aluno.partidas.Juizes`. Os testes põem um juiz falso no lugar dele.
- Cap. 10: um bean `aluno.ranking.RankingDoMes`.
- Cap. 12: uma migração do Flyway com a palavra "baralho" na descrição (por exemplo, `V3__pontos_do_baralho.sql`).
- Cap. 13: um bean `aluno.partidas.Placar`, chamado na mesma transação do lance.
- Cap. 16: o fim da partida é um evento do tipo `fim`, com a `situacao` dentro, que os dois jogadores leem em `/eventos`, também depois de um reinício. O motivo é um dos que estão em `contracts/arena.schema.json`.
- Cap. 17: a conta é cadastrada em `POST /jogadores`, e a tabela `jogador` guarda o hash da senha, com sal. A senha, o hash e o e-mail não saem em resposta nenhuma. Entrar com a senha (`POST /sessoes`) é testado no cap. 18.
- Cap. 18: `POST /sessoes` devolve `token` e `expiraEm`; a recusa é 401, com a mesma mensagem para a senha errada e para o apelido que não existe. Assistir continua livre; jogar, abrir, abandonar e ver os lances legais pedem o token. A chave não vem no repositório: os testes ligam a Arena sem `ARENA_JWT_SEGREDO`.
- Cap. 20: um bean `aluno.websocket.AoVivo`.
- Cap. 21: o nível de alguém num jogo é o número de partidas vencidas nele (do cap. 25 em diante, o Elo). Com até 2 vitórias de diferença, o par se forma logo; sem ninguém do nível, a espera vai abrindo a escolha, e dois jogadores com 3 de diferença se encontram em menos de 20 segundos.
- Cap. 22: dois pedidos com o mesmo número: um recebe 201, e o outro, 409 `/erros/numero-ocupado`, também quando duas Arenas usam o mesmo banco. Uma partida que demora a gravar não segura as outras. O teste troca o `Placar` por um que para no meio da gravação. Se um teste estoura o tempo, procure uma trava que ficou fechada.
- Cap. 23: a hora vem de um bean `java.time.Clock`; o teste põe outro, com `@Primary`, que só anda quando ele manda. Nenhuma parte da Arena que trate de tempo de partida pode chamar `Instant.now()`. O `ritmo` é aceito em `POST /partidas` e em `POST /fila` (sem `incrementoSegundos`, vale zero). O fim por tempo tem motivo `tempo`, aparece na primeira leitura depois do prazo e também chega a quem só espera. Depois de um reinício no mesmo banco, o relógio e o motivo do fim são os mesmos.
- Cap. 24: a variante, a regra e o número de lugares são os que o juiz aceita. Sem `variante`, 400 no baralho; variante, regra ou número de jogadores que não existem, 422, também em `POST /fila`, que junta duas pessoas. Quem abre sozinho joga contra o computador, que ocupa o mínimo de lugares, joga até a vez voltar para a pessoa e tem os lances guardados como os outros. Nenhuma resposta pública (`/eventos`, `/lances`) mostra carta que esteja na mão de alguém, e a palavra `semente` não aparece. No truco, quem desiste perde com a dupla, também na lista de partidas e depois de um reinício. O teste pulado do cap. 6 passa a rodar aqui.
- Cap. 25: todos começam com 1200 em cada jogo, K = 32, com um arredondamento só: o que um ganha, o outro perde. Contam as partidas entre duas contas que terminam pelo juiz, por abandono ou por tempo; não contam a anulada, a partida contra o computador e a mesa com mais de dois. `GET /ranking?jogo=` não pede token; sem `jogo`, ou com um jogo que não existe, 400. Várias partidas da mesma pessoa podem acabar ao mesmo tempo, e todas contam. O empate do teste é um afogamento em 19 lances.
- Cap. 26: só quem está em `arena.admins` cria o torneio, com a hora do início; a inscrição vale até essa hora, e a Arena segue sozinha, sem ninguém pedir. Vitória 1 ponto, empate meio, folga 1. No suíço, ninguém repete adversário nem folga duas vezes, e, com os mesmos pontos, vem antes quem tem a maior soma dos pontos dos adversários (Buchholz). No eliminatório, a primeira mesa é o primeiro contra o último, as folgas são dos primeiros, e no empate passa quem entrou na frente. Quem tem o mesmo Elo entra na ordem de inscrição. Uma rodada só aparece em `/rodadas` com todas as mesas abertas. Toda mesa tem relógio: com uma hora parada, a rodada acaba. A partida anulada dá lugar a outra, com as mesmas pessoas. Com menos de dois inscritos, o torneio fica `cancelado`. Os empates dos testes são afogamentos no xadrez: a rota `/empate` do contrato não é usada aqui.
- Cap. 27: o ranking fica guardado na memória, um por jogo, até acabar uma partida daquele jogo. Cem pedidos ao mesmo tempo, com o cache vazio, fazem uma leitura da tabela `elo`. A leitura que começou antes do fim pode responder a quem perguntou, mas não pode ficar guardada. O lance que termina a partida não espera quem está lendo o ranking. O teste conta os comandos SQL com `from elo` e sabe segurar no meio a leitura que tem `order by`.
- Cap. 28: três avisos: `comecou` para cada pessoa da mesa, `sua-vez` para a pessoa que ficou com a vez depois de um lance, `fim` para cada pessoa; o computador não recebe. O aviso é gravado na transação do lance e entregue por outro fio: um `Carteiro` lento não atrasa o lance, nem a fila de adversários, nem os relógios. Se ele lança exceção, a Arena tenta de novo, com esperas que crescem até 30 s, e os avisos dos outros continuam saindo. Um aviso pendente sobrevive ao desligamento, e duas Arenas no mesmo banco não entregam o mesmo aviso.
- Cap. 29: `Dockerfile`, `.dockerignore` e `compose.yaml` ficam na raiz. Os serviços se chamam `banco` e `arena`. O `compose.yaml` lê `ARENA_BANCO_SENHA` e `ARENA_JWT_SEGREDO`, sem valor de reserva, e a porta de fora de `ARENA_PORTA` (8080, se ninguém disser outra). A imagem tem dois estágios; o último leva o JRE 21, não roda como root e chama a Arena com o `ENTRYPOINT` em lista. O `healthcheck` do banco pergunta pela rede (`-h localhost`). O `.env` fica fora do Git e da imagem. Com o Docker ligado, um teste sobe tudo do zero, joga, desliga a Arena e confere se a partida continua lá; sem Docker, ele é pulado.
- Cap. 30: o fluxo fica em `.github/workflows/arena.yml`, ao lado do `testes.yml`, que continua como está. Ele roda em todo pull request e no push do `main`, baixa o código, instala o Java 21 e roda os testes sem esconder as falhas (`bash tests/confere-capitulos.sh` serve). O nome desse trabalho não pode ser `testes`, que já existe. Outro trabalho publica a imagem com `docker push`, só no `main`, só depois dos testes (`needs`), com o commit no nome. No alto, `permissions` só de leitura; todo trabalho tem `timeout-minutes`; toda ação tem versão. No `compose.yaml`, a Arena ganha um `image` com a versão vinda do `.env`. A regra que barra o vermelho se liga no GitHub, em Settings, e os testes não a enxergam.
- Cap. 31: `GET /actuator/health` é aberto e diz só `UP` ou `DOWN`; `GET /actuator/metrics` pede `admin`; o resto do Actuator responde 404, até para `admin`. As métricas da Arena se chamam `arena.partidas.ao.vivo` (as que correm agora, na memória) e `arena.conexoes` (as telas do cap. 20). Cada pedido vira uma linha no logger `arena.pedidos`, em INFO, com o caminho, o status, o tempo (`12ms`) e quem pediu (`quem=apelido`), também quando a Segurança o recusa com 401 ou 403. Senha, token e o que vem depois do `?` não aparecem. Na raiz, o `compose.nuvem.yaml` se soma ao `compose.yaml`: um serviço abre a 80 e a 443, guarda o certificado num volume com nome e lê `ARENA_DOMINIO`; a Arena e o banco não abrem porta ali, e o log da Arena tem tamanho máximo. O `.github/workflows/vigia.yml` pergunta por `/actuator/health` de tempos em tempos, com prazo e sem esconder a falha.
- Cap. 32: `escolas`, no detalhe do torneio, é a soma dos pontos de quem representa cada escola, também com o torneio em andamento. Duas grafias que só diferem em acento, maiúscula ou espaço são a mesma escola, e vai a grafia que mais gente usou. Quem não informou a escola fica fora da soma e continua na `classificacao`, sem o campo `escola`. No empate, vem antes a escola com menos jogadores; no empate dos dois, a posição é a mesma e a seguinte pula. A soma não muda quando a Arena reinicia.
- As propriedades `arena.espera` (cap. 3), `arena.jwt.validade` (cap. 18), `arena.arbitros` e `arena.admins` (cap. 19).

## Os adaptadores

Cada adaptador liga o jogo de um livro à Arena. Ele só usa o contrato daquele livro, e o jogo continua funcionando offline sem ele.

- `adapters/cpp/arena.cpp`: damas, livro 1 (usa a `cpp-httplib`, que vem junto).
- `adapters/java/AdaptadorArena.java`: xadrez, livro 2.
- `adapters/python/arena.py`: baralho, livro 3 (só a biblioteca padrão do Python). O baralho entra na Arena no cap. 24.

O apêndice de cada livro mostra como compilar e jogar.

## As ferramentas do torneio

Usam só o contrato e a biblioteca padrão do Python (cap. 32).

- `ferramentas/ensaio.py`: o ensaio geral, com 41 robôs e três torneios. **Só numa Arena de teste**: as contas e as partidas ficam no banco.
- `ferramentas/relatorio.py`: escreve em Markdown os resultados, a soma por escola e a taça. As perguntas do fim são suas.

## A CI

O `testes.yml` já vem pronto. A cada push, o GitHub compila tudo e roda os testes de todos os capítulos. Ele só fica vermelha se algo não compilar, ou se falhar um capítulo que você marcou em `capitulos-feitos.txt`.

## Licença

O código é MIT (veja `LICENSE`). Textos e imagens são CC BY 4.0, salvo o que estiver em `CREDITOS.md`.
