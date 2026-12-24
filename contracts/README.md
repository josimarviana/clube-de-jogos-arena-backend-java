# O contrato da Arena

É o acordo entre os programas da série: que endereços a Arena atende, o formato de cada lance, estado, evento e erro. Não mude estes arquivos nos exercícios: os testes conferem o seu programa contra eles.

| Arquivo | O que diz |
|---|---|
| `openapi.yaml` | as rotas, os corpos, os erros e o WebSocket (`x-websocket`) |
| `arena.schema.json` | o JSON dos lances, estados e situações de damas, xadrez e baralho |
| `exemplos/` | um arquivo de cada tipo, que obedece ao schema |

## Quem manda

Este repositório é a **origem**. Os outros usam o que está aqui:

| Quem usa | Como |
|---|---|
| livro 4 (Arena) | estes arquivos |
| livro 5 (web e celular) | uma cópia em `contracts/`, com a versão e o commit em `origem.json`; a CI de lá compara a cópia com este repositório |
| livros 1 a 3 | os adaptadores de rede, em `adapters/`. O contrato do motor de cada jogo é outro e mora no `contracts/` do repositório do livro |

## Versão

O número está em `info.version` do `openapi.yaml`.

- **0.8.0** (24/12/2026): o texto passou a dizer o que a Arena já fazia: o WebSocket, o 401 sem corpo e todos os tipos de erro. Nenhuma rota e nenhum corpo mudou.
- **0.7.0**: a primeira versão publicada, dos caps. 1 a 32.

## Como mudar

1. A mudança começa aqui, com versão nova e uma linha na lista acima. Campo novo e opcional não quebra ninguém; tirar ou renomear campo quebra, e pede combinar com os livros que usam.
2. A Arena passa a cumprir o que foi escrito, com teste.
3. O livro 5 atualiza a cópia, o `origem.json` e os tipos de `api.ts` e `arena.ts`.

## O que ainda não existe

Estes pedidos ainda não têm rota. Eles entram no contrato junto com a Arena que os atende, porque um teste do cap. 16 compara as rotas escritas com as que existem:

- mandar uma mensagem no chat (o evento `chat` já está previsto);
- saber quem está na sala de espera e levar um convite;
- aceitar pedidos de uma página em outro endereço (CORS).
