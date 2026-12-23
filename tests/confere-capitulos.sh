#!/usr/bin/env bash
# Roda os testes de alguns capítulos e falha se algum não passar.
# Uso: bash tests/confere-capitulos.sh [N N ...]
#   Sem números, usa os capítulos listados em capitulos-feitos.txt (um por linha).
set -u
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
if [ $# -gt 0 ]; then caps="$*"; else caps="$(grep -Eo '^[0-9]+' "$RAIZ/capitulos-feitos.txt" 2>/dev/null)"; fi
[ -n "$caps" ] || { echo "Nenhum capítulo marcado como feito em capitulos-feitos.txt."; exit 0; }
filtro=""
for n in $caps; do
  NN=$(printf '%02d' "$((10#$n))")
  ls "$RAIZ/tests/cap$NN"/*Test.java >/dev/null 2>&1 || { echo "cap. $NN: os testes chegam com o capítulo"; continue; }
  filtro="${filtro:+$filtro,}cap$NN.*Test"
done
# Cap. 14 em diante: os testes de unidade que você escreveu em tests/aluno/ rodam junto, sempre.
[ -z "$(find "$RAIZ/tests/aluno" -name '*Test.java' 2>/dev/null)" ] || filtro="${filtro:+$filtro,}aluno/**/*Test"
[ -n "$filtro" ] || exit 0
cd "$RAIZ" && ./mvnw -B -q test -Dtest="$filtro" -Dsurefire.failIfNoSpecifiedTests=false
