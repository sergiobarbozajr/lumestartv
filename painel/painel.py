#!/usr/bin/env python3
"""
Painel de contas do LumeStarTV: cadastro de usuários, vencimento, pagamento, prazo para reativar
e até 3 aparelhos por conta. Só Python (sem instalar nada) e banco SQLite num arquivo.

Rodar:   python painel.py            (porta 8080; outra: PORTA=9000 python painel.py)
Painel:  http://IP-do-computador:8080/admin
API do app: POST /api/entrar, /api/estado, /api/sair (JSON)

Na primeira vez o painel pede para criar a senha do administrador.
Online: rodar atrás de HTTPS (ex.: um proxy com certificado); senhas nunca trafegam sem criptografia na internet.
"""
import datetime as dt, hashlib, hmac, html, json, os, secrets, sqlite3, threading, time, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PASTA = os.path.dirname(os.path.abspath(__file__))
BANCO = os.environ.get("BANCO", os.path.join(PASTA, "painel.db"))
PORTA = int(os.environ.get("PORTA", "8080"))
MAX_APARELHOS = 3
trava = threading.Lock()

def db():
    c = sqlite3.connect(BANCO, check_same_thread=False); c.row_factory = sqlite3.Row; return c

def iniciar():
    with db() as c:
        c.executescript("""
        create table if not exists admin(usuario text primary key, hash text, sal text);
        create table if not exists sessao(token text primary key, criado real);
        create table if not exists conta(id integer primary key, usuario text unique, hash text, sal text, nome text,
            vence text, pago_em text, reativar_dias integer default 7, ativo integer default 1, criado text);
        create table if not exists aparelho(id integer primary key, conta_id integer, aparelho text, nome text, token text unique, visto text);
        """)
        if c.execute("select count(*) from conta").fetchone()[0] == 0:
            # conta de teste pedida pelo dono do app; troque a senha antes de liberar para clientes
            criar_conta(c, "sbj1994", "1994", "Teste", (hoje() + dt.timedelta(days=30)).isoformat())

def hoje(): return dt.date.today()
def hash_senha(s, sal=None):
    sal = sal or secrets.token_hex(16)
    return hashlib.pbkdf2_hmac("sha256", s.encode(), bytes.fromhex(sal), 200_000).hex(), sal
def confere(s, h, sal): return hmac.compare_digest(hash_senha(s, sal)[0], h)

def criar_conta(c, usuario, senha, nome, vence):
    h, sal = hash_senha(senha)
    c.execute("insert into conta(usuario,hash,sal,nome,vence,pago_em,criado) values(?,?,?,?,?,?,?)",
              (usuario.strip().lower(), h, sal, nome, vence, hoje().isoformat(), dt.datetime.now().isoformat(timespec="seconds")))

def estado(conta):
    """ativa | vencida (ainda no prazo para reativar) | expirada | bloqueada"""
    if not conta["ativo"]: return "bloqueada"
    v = dt.date.fromisoformat(conta["vence"])
    if hoje() <= v: return "ativa"
    if hoje() <= v + dt.timedelta(days=conta["reativar_dias"] or 0): return "vencida"
    return "expirada"

def resumo(conta, token=None):
    v = dt.date.fromisoformat(conta["vence"]); e = estado(conta)
    r = {"ok": True, "usuario": conta["usuario"], "nome": conta["nome"] or "", "estado": e, "premium": e == "ativa",
         "vence": v.isoformat(), "reativar_ate": (v + dt.timedelta(days=conta["reativar_dias"] or 0)).isoformat()}
    if token: r["token"] = token
    return r

falhas = {}
def bloqueado(ip):
    agora = time.time(); l = [t for t in falhas.get(ip, []) if agora - t < 900]; falhas[ip] = l
    return len(l) >= 10

# ---------------- páginas do painel ----------------
CSS = """<meta name=viewport content="width=device-width,initial-scale=1"><style>
body{margin:0;font-family:system-ui,sans-serif;background:#050816;color:#eef2ff;padding:20px;max-width:1100px}
h1{margin:0 0 14px}h2{font-size:17px;margin:22px 0 8px}a{color:#5aa8ff}
table{border-collapse:collapse;width:100%;font-size:14px}td,th{padding:8px;border-bottom:1px solid #243069;text-align:left;vertical-align:top}
form.box{background:#0e1538;border:1px solid #243069;border-radius:14px;padding:14px;display:flex;gap:8px;flex-wrap:wrap;align-items:end}
label{display:flex;flex-direction:column;font-size:12px;color:#9aa6d6;gap:4px}
input,select{font-size:15px;padding:8px;border-radius:8px;border:1px solid #243069;background:#050816;color:#eef2ff}
button{font-size:14px;font-weight:700;padding:9px 12px;border:0;border-radius:8px;background:linear-gradient(90deg,#5aa8ff,#b48cff);color:#050816;cursor:pointer}
button.sec{background:#243069;color:#eef2ff}.ativa{color:#52d6a8}.vencida{color:#ffd166}.expirada,.bloqueada{color:#ff6f8e}
.msg{padding:10px;border-radius:10px;background:#0e1538;margin-bottom:12px}</style>"""

def pagina(corpo, titulo="Painel LumeStarTV"):
    return f"<!doctype html><html lang=pt-BR><head><meta charset=utf-8><title>{titulo}</title>{CSS}</head><body>{corpo}</body></html>"
def e(s): return html.escape(str(s or ""))
def br(d):
    try: return dt.date.fromisoformat(d).strftime("%d/%m/%Y")
    except Exception: return e(d)

class H(BaseHTTPRequestHandler):
    server_version = "LumeStarPainel"
    def log_message(self, *a): pass

    def responder(self, cod, corpo, tipo="text/html; charset=utf-8", extra=None):
        b = corpo.encode() if isinstance(corpo, str) else corpo
        self.send_response(cod); self.send_header("Content-Type", tipo); self.send_header("Content-Length", str(len(b)))
        self.send_header("Cache-Control", "no-store"); self.send_header("X-Frame-Options", "DENY")
        for k, v in (extra or {}).items(): self.send_header(k, v)
        self.end_headers(); self.wfile.write(b)
    def json(self, cod, obj): self.responder(cod, json.dumps(obj, ensure_ascii=False), "application/json; charset=utf-8")
    def ir(self, para, cookie=None):
        self.send_response(303); self.send_header("Location", para)
        if cookie: self.send_header("Set-Cookie", cookie)
        self.send_header("Content-Length", "0"); self.end_headers()
    def corpo(self):
        n = int(self.headers.get("Content-Length") or 0)
        return self.rfile.read(min(n, 20000)).decode("utf-8", "replace") if n > 0 else ""
    def form(self): return {k: v[0] for k, v in urllib.parse.parse_qs(self.corpo(), keep_blank_values=True).items()}
    def admin_ok(self):
        ck = self.headers.get("Cookie") or ""
        tok = next((p.split("=", 1)[1] for p in ck.split("; ") if p.startswith("painel=")), "")
        if not tok: return False
        with db() as c:
            r = c.execute("select criado from sessao where token=?", (tok,)).fetchone()
            return bool(r and time.time() - r["criado"] < 12 * 3600)

    # -------- GET --------
    def do_GET(self):
        p = urllib.parse.urlparse(self.path); q = dict(urllib.parse.parse_qsl(p.query))
        if p.path in ("/", "/admin"):
            with db() as c: tem_admin = c.execute("select count(*) from admin").fetchone()[0] > 0
            if not tem_admin: return self.responder(200, pagina("""<h1>Painel LumeStarTV</h1><p>Primeiro acesso: crie o administrador.</p>
                <form class=box method=post action=/admin/criar><label>Usuário<input name=u required></label>
                <label>Senha (mín. 8)<input name=s type=password minlength=8 required></label><button>Criar</button></form>"""))
            if not self.admin_ok(): return self.responder(200, pagina(f"""<h1>Painel LumeStarTV</h1>{'<div class=msg>Usuário ou senha errados.</div>' if q.get('erro') else ''}
                <form class=box method=post action=/admin/entrar><label>Usuário<input name=u required></label>
                <label>Senha<input name=s type=password required></label><button>Entrar</button></form>"""))
            return self.responder(200, self.lista(q.get("msg", "")))
        if p.path == "/saude": return self.json(200, {"ok": True})
        self.responder(404, pagina("<h1>Não encontrado</h1>"))

    def lista(self, msg):
        with db() as c:
            contas = c.execute("select * from conta order by usuario").fetchall()
            aps = {}
            for a in c.execute("select * from aparelho order by visto desc"): aps.setdefault(a["conta_id"], []).append(a)
        linhas = ""
        for k in contas:
            st = estado(k); lista_ap = aps.get(k["id"], [])
            ap_html = "".join(f"<div>{e(a['nome'] or 'Aparelho')} · {e((a['visto'] or '')[:16].replace('T',' '))} "
                              f"<form style=display:inline method=post action=/admin/aparelho><input type=hidden name=id value={a['id']}><button class=sec>remover</button></form></div>" for a in lista_ap) or "—"
            linhas += f"""<tr><td><b>{e(k['usuario'])}</b><br>{e(k['nome'])}</td><td class={st}>{st}</td>
              <td>vence {br(k['vence'])}<br>pago {br(k['pago_em'])}<br>reativar até {k['reativar_dias']} dias</td>
              <td>{len(lista_ap)}/{MAX_APARELHOS}<br>{ap_html}</td>
              <td><form class=box method=post action=/admin/editar><input type=hidden name=id value={k['id']}>
                <label>Vence<input type=date name=vence value={e(k['vence'])}></label>
                <label>Pago em<input type=date name=pago_em value={e(k['pago_em'])}></label>
                <label>Dias p/ reativar<input type=number name=reativar_dias min=0 max=90 value={k['reativar_dias']} style=width:70px></label>
                <label>Situação<select name=ativo><option value=1 {'selected' if k['ativo'] else ''}>liberada</option><option value=0 {'' if k['ativo'] else 'selected'}>bloqueada</option></select></label>
                <label>Nova senha<input name=senha type=password placeholder="(manter)"></label>
                <button>Salvar</button></form>
                <form method=post action=/admin/pagar style=margin-top:6px><input type=hidden name=id value={k['id']}><button>Pagamento recebido: +30 dias</button></form></td></tr>"""
        return pagina(f"""<h1>Painel LumeStarTV</h1>{f'<div class=msg>{e(msg)}</div>' if msg else ''}
          <h2>Nova conta</h2><form class=box method=post action=/admin/nova>
          <label>Usuário<input name=usuario required></label><label>Senha<input name=senha type=password required></label>
          <label>Nome<input name=nome></label><label>Vence<input type=date name=vence value={(hoje()+dt.timedelta(days=30)).isoformat()} required></label>
          <button>Criar conta</button></form>
          <h2>Contas ({len(contas)})</h2><table><tr><th>Conta</th><th>Situação</th><th>Datas</th><th>Aparelhos</th><th>Alterar</th></tr>{linhas}</table>
          <p><form method=post action=/admin/sair><button class=sec>Sair do painel</button></form></p>""")

    # -------- POST --------
    def do_POST(self):
        p = urllib.parse.urlparse(self.path).path
        if p.startswith("/api/"): return self.api(p)
        f = self.form()
        if p == "/admin/criar":
            with trava, db() as c:
                if c.execute("select count(*) from admin").fetchone()[0] > 0 or len(f.get("s", "")) < 8: return self.ir("/admin")
                h, sal = hash_senha(f["s"]); c.execute("insert into admin values(?,?,?)", (f.get("u", "admin").strip(), h, sal))
            return self.ir("/admin")
        if p == "/admin/entrar":
            ip = self.client_address[0]
            if bloqueado(ip): return self.ir("/admin?erro=1")
            with db() as c:
                r = c.execute("select * from admin where usuario=?", (f.get("u", "").strip(),)).fetchone()
                if not r or not confere(f.get("s", ""), r["hash"], r["sal"]):
                    falhas.setdefault(ip, []).append(time.time()); return self.ir("/admin?erro=1")
                tok = secrets.token_urlsafe(32); c.execute("insert into sessao values(?,?)", (tok, time.time()))
            return self.ir("/admin", f"painel={tok}; HttpOnly; SameSite=Strict; Path=/; Max-Age=43200")
        if not self.admin_ok(): return self.ir("/admin")
        msg = "Salvo."
        with trava, db() as c:
            if p == "/admin/sair": c.execute("delete from sessao"); return self.ir("/admin", "painel=; Max-Age=0; Path=/")
            elif p == "/admin/nova":
                try: criar_conta(c, f["usuario"], f["senha"], f.get("nome", ""), f["vence"]); msg = "Conta criada."
                except sqlite3.IntegrityError: msg = "Esse usuário já existe."
            elif p == "/admin/editar":
                c.execute("update conta set vence=?, pago_em=?, reativar_dias=?, ativo=? where id=?",
                          (f["vence"], f.get("pago_em") or None, int(f.get("reativar_dias") or 0), int(f.get("ativo", "1")), int(f["id"])))
                if f.get("senha"):
                    h, sal = hash_senha(f["senha"]); c.execute("update conta set hash=?, sal=? where id=?", (h, sal, int(f["id"])))
                    c.execute("delete from aparelho where conta_id=?", (int(f["id"]),)); msg = "Salvo. Senha trocada: os aparelhos precisam entrar de novo."
            elif p == "/admin/pagar":
                k = c.execute("select * from conta where id=?", (int(f["id"]),)).fetchone()
                base = max(dt.date.fromisoformat(k["vence"]), hoje())
                c.execute("update conta set vence=?, pago_em=?, ativo=1 where id=?", ((base + dt.timedelta(days=30)).isoformat(), hoje().isoformat(), k["id"]))
                msg = f"Pagamento registrado: {k['usuario']} vence em {br((base + dt.timedelta(days=30)).isoformat())}."
            elif p == "/admin/aparelho":
                c.execute("delete from aparelho where id=?", (int(f["id"]),)); msg = "Aparelho removido."
        self.ir("/admin?msg=" + urllib.parse.quote(msg))

    def api(self, p):
        try: d = json.loads(self.corpo() or "{}")
        except Exception: return self.json(400, {"ok": False, "erro": "Pedido inválido."})
        ip = self.client_address[0]
        with trava, db() as c:
            if p == "/api/entrar":
                if bloqueado(ip): return self.json(429, {"ok": False, "erro": "Muitas tentativas. Espere 15 minutos."})
                k = c.execute("select * from conta where usuario=?", (str(d.get("usuario", "")).strip().lower(),)).fetchone()
                if not k or not confere(str(d.get("senha", "")), k["hash"], k["sal"]):
                    falhas.setdefault(ip, []).append(time.time()); return self.json(401, {"ok": False, "erro": "Usuário ou senha errados."})
                ap = str(d.get("aparelho", ""))[:64] or secrets.token_hex(8)
                ja = c.execute("select id from aparelho where conta_id=? and aparelho=?", (k["id"], ap)).fetchone()
                n = c.execute("select count(*) from aparelho where conta_id=?", (k["id"],)).fetchone()[0]
                if not ja and n >= MAX_APARELHOS:
                    return self.json(403, {"ok": False, "erro": f"Esta conta já está em {MAX_APARELHOS} aparelhos. Saia da conta em um deles ou peça para liberar."})
                tok = secrets.token_urlsafe(32); agora = dt.datetime.now().isoformat(timespec="seconds")
                if ja: c.execute("update aparelho set token=?, nome=?, visto=? where id=?", (tok, str(d.get("nome", ""))[:60], agora, ja["id"]))
                else: c.execute("insert into aparelho(conta_id,aparelho,nome,token,visto) values(?,?,?,?,?)", (k["id"], ap, str(d.get("nome", ""))[:60], tok, agora))
                return self.json(200, resumo(k, tok))
            a = c.execute("select * from aparelho where token=?", (str(d.get("token", "")),)).fetchone()
            if not a: return self.json(401, {"ok": False, "erro": "Sessão encerrada. Entre de novo."})
            if p == "/api/sair":
                c.execute("delete from aparelho where id=?", (a["id"],)); return self.json(200, {"ok": True})
            if p == "/api/estado":
                c.execute("update aparelho set visto=? where id=?", (dt.datetime.now().isoformat(timespec="seconds"), a["id"]))
                k = c.execute("select * from conta where id=?", (a["conta_id"],)).fetchone()
                return self.json(200, resumo(k))
        self.json(404, {"ok": False})

if __name__ == "__main__":
    iniciar()
    print(f"Painel LumeStarTV em http://0.0.0.0:{PORTA}/admin  (banco: {BANCO})")
    ThreadingHTTPServer(("0.0.0.0", PORTA), H).serve_forever()
