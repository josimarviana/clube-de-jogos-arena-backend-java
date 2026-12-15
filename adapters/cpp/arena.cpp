// arena.cpp: liga o seu motor de damas (livro 1) à Arena do Córrego Rico.
// Programa pronto: você não precisa mudar nada aqui. Ele usa só as funções do contrato (motor.h).
//
// Compilar (na raiz do repositório clube-de-jogos-damas-cpp):
//   g++ -std=c++20 -O2 -I contracts -I adapters adapters/arena.cpp student-engine/motor.cpp -o arena
//   (no Linux, acrescente -pthread; no Windows/MSYS2, acrescente -lws2_32)
// Para HTTPS (a Arena publicada), acrescente: -DCPPHTTPLIB_OPENSSL_SUPPORT -lssl -lcrypto
//
// Usar:
//   ./arena APELIDO SENHA computador          joga contra o computador da Arena
//   ./arena APELIDO SENHA fila                entra na fila e espera um adversário
//   ./arena APELIDO SENHA desafiar OUTRO      desafia outro jogador
//   ./arena APELIDO SENHA partida ID          entra numa partida que já existe
// Opções: --nivel 0 ou --nivel 1 faz o seu lance_do_computador jogar por você; sem isso, você digita.
// O endereço da Arena vem da variável ARENA_URL (padrão: http://localhost:8080).

#include "httplib.h"
#include "motor.h"

#include <cctype>
#include <cstdlib>
#include <ctime>
#include <iostream>
#include <map>
#include <string>
#include <vector>

using namespace std;

// ---------------------------------------------------------------- JSON pequeno
// A Arena fala JSON. Aqui vai só o necessário: ler um valor e montar os poucos pedidos à mão.

struct Json {
    char tipo = 'n';                 // n (null), b, d (número), s, a (lista), o (objeto)
    bool booleano = false;
    double numero = 0;
    string texto;
    vector<Json> lista;
    map<string, Json> campos;
};

void pular_espacos(const string& s, size_t& i) {
    while (i < s.size() && isspace((unsigned char) s[i])) i++;
}

bool ler_json(const string& s, size_t& i, Json& v);

bool ler_texto_json(const string& s, size_t& i, string& out) {
    if (i >= s.size() || s[i] != '"') return false;
    i++;
    while (i < s.size() && s[i] != '"') {
        if (s[i] == '\\' && i + 1 < s.size()) {
            i++;
            char c = s[i];
            if (c == 'n') out += '\n';
            else if (c == 't') out += '\t';
            else if (c == 'u' && i + 4 < s.size()) {
                unsigned cp = stoul(s.substr(i + 1, 4), nullptr, 16);
                i += 4;
                if (cp < 0x80) out += (char) cp;
                else if (cp < 0x800) { out += (char) (0xC0 | (cp >> 6)); out += (char) (0x80 | (cp & 0x3F)); }
                else { out += (char) (0xE0 | (cp >> 12)); out += (char) (0x80 | ((cp >> 6) & 0x3F)); out += (char) (0x80 | (cp & 0x3F)); }
            } else out += c;
        } else out += s[i];
        i++;
    }
    if (i >= s.size()) return false;
    i++;
    return true;
}

bool ler_json(const string& s, size_t& i, Json& v) {
    pular_espacos(s, i);
    if (i >= s.size()) return false;
    char c = s[i];
    if (c == '{') {
        v.tipo = 'o';
        i++;
        pular_espacos(s, i);
        if (i < s.size() && s[i] == '}') { i++; return true; }
        while (true) {
            pular_espacos(s, i);
            string chave;
            if (!ler_texto_json(s, i, chave)) return false;
            pular_espacos(s, i);
            if (i >= s.size() || s[i] != ':') return false;
            i++;
            Json item;
            if (!ler_json(s, i, item)) return false;
            v.campos[chave] = item;
            pular_espacos(s, i);
            if (i < s.size() && s[i] == ',') { i++; continue; }
            if (i < s.size() && s[i] == '}') { i++; return true; }
            return false;
        }
    }
    if (c == '[') {
        v.tipo = 'a';
        i++;
        pular_espacos(s, i);
        if (i < s.size() && s[i] == ']') { i++; return true; }
        while (true) {
            Json item;
            if (!ler_json(s, i, item)) return false;
            v.lista.push_back(item);
            pular_espacos(s, i);
            if (i < s.size() && s[i] == ',') { i++; continue; }
            if (i < s.size() && s[i] == ']') { i++; return true; }
            return false;
        }
    }
    if (c == '"') { v.tipo = 's'; return ler_texto_json(s, i, v.texto); }
    if (s.compare(i, 4, "true") == 0) { v.tipo = 'b'; v.booleano = true; i += 4; return true; }
    if (s.compare(i, 5, "false") == 0) { v.tipo = 'b'; i += 5; return true; }
    if (s.compare(i, 4, "null") == 0) { v.tipo = 'n'; i += 4; return true; }
    size_t fim = i;
    while (fim < s.size() && (isdigit((unsigned char) s[fim]) || s[fim] == '-' || s[fim] == '.' || s[fim] == 'e' || s[fim] == 'E' || s[fim] == '+')) fim++;
    if (fim == i) return false;
    v.tipo = 'd';
    v.numero = stod(s.substr(i, fim - i));
    i = fim;
    return true;
}

Json json_de(const string& s) {
    Json v;
    size_t i = 0;
    if (!ler_json(s, i, v)) v = Json();
    return v;
}

const Json& campo(const Json& v, const string& nome) {
    static const Json nada;
    auto it = v.campos.find(nome);
    return it == v.campos.end() ? nada : it->second;
}

int inteiro(const Json& v) { return (int) v.numero; }

string aspas(const string& s) {
    string r = "\"";
    for (char c : s) {
        if (c == '"' || c == '\\') r += '\\';
        r += c;
    }
    return r + "\"";
}

// ---------------------------------------------------------------- lances: contrato <-> Arena

string lance_para_json(const Lance& l) {
    string r = "{\"jogo\":\"damas\",\"de\":" + to_string(l.origem) + ",\"para\":" + to_string(l.destino);
    if (!l.paradas.empty()) {
        r += ",\"paradas\":[";
        for (size_t i = 0; i < l.paradas.size(); i++) r += (i ? "," : "") + to_string(l.paradas[i]);
        r += "]";
    }
    return r + "}";
}

Lance lance_de_json(const Json& j) {
    Lance l;
    l.origem = inteiro(campo(j, "de"));
    l.destino = inteiro(campo(j, "para"));
    for (const Json& p : campo(j, "paradas").lista) l.paradas.push_back(inteiro(p));
    return l;
}

// ---------------------------------------------------------------- conversa com a Arena

struct Conexao {
    string url;
    string token;
};

httplib::Result pedir(const Conexao& c, const string& metodo, const string& caminho, const string& corpo = "") {
    httplib::Client cliente(c.url);
    cliente.set_read_timeout(40, 0);
    httplib::Headers cabecalhos;
    if (!c.token.empty()) cabecalhos.emplace("Authorization", "Bearer " + c.token);
    if (metodo == "GET") return cliente.Get(caminho, cabecalhos);
    if (metodo == "DELETE") return cliente.Delete(caminho, cabecalhos);
    return cliente.Post(caminho, cabecalhos, corpo, "application/json");
}

bool resposta_ok(const httplib::Result& r, const string& o_que) {
    if (!r) {
        cerr << "Não consegui falar com a Arena (" << o_que << "): " << httplib::to_string(r.error()) << "\n";
        return false;
    }
    if (r->status >= 300) {
        Json e = json_de(r->body);
        cerr << "A Arena recusou (" << o_que << ", " << r->status << "): " << campo(e, "detail").texto << "\n";
        return false;
    }
    return true;
}

void mostrar(const Partida& p) {
    cout << "\n";
    for (int linha = 0; linha < TAMANHO; linha++) {
        cout << "  ";
        for (int coluna = 0; coluna < TAMANHO; coluna++) cout << peca_em(p, linha, coluna) << ' ';
        cout << "\n";
    }
}

string lista_de_lances(const vector<Lance>& lances) {
    string r;
    for (const Lance& l : lances) r += para_texto(l) + "  ";
    return r;
}

// Escolhe o lance da vez: pelo seu computador (nivel 0 ou 1) ou pelo teclado.
bool escolher(const Partida& p, int nivel, Lance& escolhido) {
    if (nivel >= 0) {
        escolhido = lance_do_computador(p, nivel);
        return escolhido.origem != 0;
    }
    mostrar(p);
    cout << "Lances legais (pelo seu motor): " << lista_de_lances(lances_legais(p)) << "\n";
    while (true) {
        cout << "Seu lance (ou 'desisto'): ";
        string texto;
        if (!getline(cin, texto) || texto == "desisto") return false;
        if (!de_texto(texto, escolhido)) { cout << "Não entendi. Escreva como 22-18 ou 27x18x9.\n"; continue; }
        if (!eh_legal(p, escolhido)) { cout << "O seu motor diz que esse lance não vale.\n"; continue; }
        return true;
    }
}

int main(int argc, char* argv[]) {
    if (argc < 4) {
        cerr << "Uso: arena APELIDO SENHA (computador | fila | desafiar OUTRO | partida ID) [--nivel 0|1]\n";
        return 2;
    }
    Conexao c;
    c.url = getenv("ARENA_URL") ? getenv("ARENA_URL") : "http://localhost:8080";
    string apelido = argv[1], senha = argv[2], modo = argv[3], alvo = argc > 4 ? argv[4] : "";
    int nivel = -1;
    for (int i = 4; i + 1 < argc; i++) if (string(argv[i]) == "--nivel") nivel = atoi(argv[i + 1]);
    semear((unsigned) time(nullptr));

    // 1. Entrar
    auto r = pedir(c, "POST", "/api/v1/sessoes", "{\"apelido\":" + aspas(apelido) + ",\"senha\":" + aspas(senha) + "}");
    if (!resposta_ok(r, "entrada")) return 1;
    c.token = campo(json_de(r->body), "token").texto;
    cout << "Entrou na Arena como " << apelido << ".\n";

    // 2. Achar a partida
    string id;
    if (modo == "computador" || modo == "desafiar") {
        string corpo = "{\"jogo\":\"damas\"";
        if (modo == "desafiar") corpo += ",\"adversarios\":[" + aspas(alvo) + "]";
        r = pedir(c, "POST", "/api/v1/partidas", corpo + "}");
        if (!resposta_ok(r, "nova partida")) return 1;
        id = campo(json_de(r->body), "id").texto;
    } else if (modo == "fila") {
        r = pedir(c, "POST", "/api/v1/fila", "{\"jogo\":\"damas\"}");
        if (!resposta_ok(r, "fila")) return 1;
        int depois = inteiro(campo(json_de(r->body), "ultimoEvento"));
        cout << "Na fila. Esperando um adversário...\n";
        while (id.empty()) {
            r = pedir(c, "GET", "/api/v1/fila/eventos?depois=" + to_string(depois));
            if (!resposta_ok(r, "fila")) return 1;
            for (const Json& e : json_de(r->body).lista) {
                depois = inteiro(campo(e, "numero"));
                if (campo(e, "tipo").texto == "partida-criada") id = campo(e, "partida").texto;
            }
        }
    } else if (modo == "partida") {
        id = alvo;
    } else {
        cerr << "Modo desconhecido: " << modo << "\n";
        return 2;
    }
    cout << "Partida " << id << "\n";

    // 3. Acertar o seu motor com o que já foi jogado
    r = pedir(c, "GET", "/api/v1/partidas/" + id);
    if (!resposta_ok(r, "partida")) return 1;
    Json partida = json_de(r->body);
    if (campo(partida, "meuAssento").tipo != 'd') { cerr << "Você não joga esta partida.\n"; return 1; }
    char minha_cor = inteiro(campo(partida, "meuAssento")) == 0 ? BRANCAS : PRETAS;
    int depois = inteiro(campo(partida, "ultimoEvento"));
    cout << "Você joga com as " << (minha_cor == BRANCAS ? "brancas" : "pretas") << ".\n";

    Partida p = nova_partida();
    r = pedir(c, "GET", "/api/v1/partidas/" + id + "/lances");
    if (!resposta_ok(r, "lances")) return 1;
    for (const Json& lj : json_de(r->body).lista) {
        if (!jogar(p, lance_de_json(campo(lj, "lance")))) {
            cerr << "O seu motor não aceitou o lance " << campo(campo(lj, "lance"), "texto").texto
                 << ", que a Arena aceitou. Confira as regras do seu motor.\n";
            return 1;
        }
    }
    bool terminou = campo(campo(partida, "situacao"), "terminou").booleano;

    // 4. Jogar até o fim
    while (!terminou) {
        if (situacao(p) == EM_ANDAMENTO && vez(p) == minha_cor) {
            Lance l;
            if (!escolher(p, nivel, l)) {
                resposta_ok(pedir(c, "POST", "/api/v1/partidas/" + id + "/abandono"), "abandono");
                cout << "Você abandonou a partida.\n";
                return 0;
            }
            string corpo = "{\"numero\":" + to_string(p.historico.size() + 1) + ",\"lance\":" + lance_para_json(l) + "}";
            r = pedir(c, "POST", "/api/v1/partidas/" + id + "/lances", corpo);
            if (r && r->status == 422) {
                Json e = json_de(r->body);
                cout << "\nA Arena recusou " << para_texto(l) << ", que o seu motor achou legal.\n";
                cout << "  Lances legais pelo seu motor: " << lista_de_lances(lances_legais(p)) << "\n";
                cout << "  Lances legais pela Arena:     ";
                for (const Json& x : campo(e, "lancesLegais").lista) cout << campo(x, "texto").texto << "  ";
                cout << "\nO seu motor tem um erro de regra. Confira os testes do capítulo.\n";
                return 1;
            }
            if (!resposta_ok(r, "lance")) return 1;
            jogar(p, l);
            cout << "Você jogou " << para_texto(l) << ".\n";
            continue;
        }
        r = pedir(c, "GET", "/api/v1/partidas/" + id + "/eventos?depois=" + to_string(depois));
        if (!resposta_ok(r, "eventos")) return 1;
        for (const Json& e : json_de(r->body).lista) {
            depois = inteiro(campo(e, "numero"));
            string tipo = campo(e, "tipo").texto;
            if (tipo == "lance") {
                const Json& lj = campo(e, "lance");
                if (inteiro(campo(lj, "numero")) <= (int) p.historico.size()) continue;   // o seu, já aplicado
                Lance l = lance_de_json(campo(lj, "lance"));
                if (!jogar(p, l)) {
                    cerr << "O seu motor não aceitou " << campo(campo(lj, "lance"), "texto").texto
                         << ", que a Arena aceitou. Confira as regras do seu motor.\n";
                    return 1;
                }
                cout << "O adversário jogou " << para_texto(l) << ".\n";
            } else if (tipo == "empate-proposto") {
                cout << "O adversário propôs empate.\n";
            } else if (tipo == "fim") {
                const Json& s = campo(e, "situacao");
                terminou = true;
                mostrar(p);
                string motivo = campo(s, "motivo").texto;
                if (campo(s, "vencedores").lista.empty()) cout << "Fim: empate (" << motivo << ").\n";
                else {
                    bool ganhei = (inteiro(campo(s, "vencedores").lista[0]) == 0) == (minha_cor == BRANCAS);
                    cout << "Fim: " << (ganhei ? "você venceu" : "você perdeu") << " (" << motivo << ").\n";
                }
            }
        }
    }
    return 0;
}
