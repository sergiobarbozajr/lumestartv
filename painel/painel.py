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
ARQ_CHAVE = os.environ.get("CHAVE", os.path.join(PASTA, "painel.chave"))

def chave():
    """Chave para guardar as senhas dos clientes de forma que o administrador possa ver (fica em painel.chave, separada do banco)."""
    if not os.path.exists(ARQ_CHAVE):
        with open(ARQ_CHAVE, "w") as fh: fh.write(secrets.token_hex(32))
    return bytes.fromhex(open(ARQ_CHAVE).read().strip())

def _fluxo(k, nonce, n):
    out = b""; i = 0
    while len(out) < n: out += hmac.new(k, nonce + i.to_bytes(4, "big"), hashlib.sha256).digest(); i += 1
    return out[:n]

def cifra(texto):
    k = chave(); nonce = secrets.token_bytes(16); b = texto.encode()
    ct = bytes(x ^ y for x, y in zip(b, _fluxo(k, nonce, len(b))))
    tag = hmac.new(k, nonce + ct, hashlib.sha256).digest()[:8]
    return (nonce + tag + ct).hex()

def decifra(h):
    try:
        k = chave(); raw = bytes.fromhex(h); nonce, tag, ct = raw[:16], raw[16:24], raw[24:]
        if not hmac.compare_digest(tag, hmac.new(k, nonce + ct, hashlib.sha256).digest()[:8]): return None
        return bytes(x ^ y for x, y in zip(ct, _fluxo(k, nonce, len(ct)))).decode()
    except Exception: return None

def registrar(c, acao, usuario="", detalhe=""):
    c.execute("insert into historico(quando,acao,usuario,detalhe) values(?,?,?,?)",
              (dt.datetime.now().isoformat(timespec="seconds"), acao, usuario, detalhe[:300]))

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
        create table if not exists historico(id integer primary key, quando text, acao text, usuario text, detalhe text);
        """)
        c.execute("create table if not exists config(chave text primary key, valor text)")
        for col in ("senha_cifrada text", "sobrenome text", "whatsapp text", "servidor text", "teste integer default 0", "origem text", "aparelho_cad text"):
            try: c.execute("alter table conta add column " + col)
            except sqlite3.OperationalError: pass
        c.execute("insert or ignore into config values('dias_teste','1')")
        # conta de teste criada antes desta versão: guarda a senha conhecida para aparecer no painel
        k = c.execute("select * from conta where usuario='sbj1994' and senha_cifrada is null").fetchone()
        if k and confere("1994", k["hash"], k["sal"]): c.execute("update conta set senha_cifrada=? where id=?", (cifra("1994"), k["id"]))
        # (a conta de teste "sbj1994" não é mais criada automaticamente; crie as contas reais pelo painel)

def hoje(): return dt.date.today()
def data(txt):
    """Data do banco; vazia ou inválida vira None (o painel não quebra por causa dela)."""
    try: return dt.date.fromisoformat(str(txt or "").strip())
    except ValueError: return None
def hash_senha(s, sal=None):
    sal = sal or secrets.token_hex(16)
    return hashlib.pbkdf2_hmac("sha256", s.encode(), bytes.fromhex(sal), 200_000).hex(), sal
def confere(s, h, sal): return hmac.compare_digest(hash_senha(s, sal)[0], h)

def criar_conta(c, usuario, senha, nome, vence, sobrenome="", whatsapp="", teste=0, origem="painel", aparelho_cad=None, pago=True):
    h, sal = hash_senha(senha)
    c.execute("insert into conta(usuario,hash,sal,nome,vence,pago_em,criado,senha_cifrada,sobrenome,whatsapp,teste,origem,aparelho_cad) values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
              (usuario.strip().lower(), h, sal, nome, vence, hoje().isoformat() if pago else None, dt.datetime.now().isoformat(timespec="seconds"),
               cifra(senha), sobrenome, whatsapp, teste, origem, aparelho_cad))
    registrar(c, "Conta criada" + (" pelo app (teste grátis)" if origem == "app" else ""), usuario.strip().lower(),
              f"{(nome + ' ' + (sobrenome or '')).strip() or '—'}{' · WhatsApp ' + whatsapp if whatsapp else ''} · vence {vence}")

def config(c, chave, padrao=""):
    r = c.execute("select valor from config where chave=?", (chave,)).fetchone()
    return r["valor"] if r else padrao

def novo_codigo(c):
    """Código do usuário: 7 números (fácil de digitar no controle), sem repetir."""
    while True:
        cod = str(secrets.randbelow(9_000_000) + 1_000_000)
        if not c.execute("select 1 from conta where usuario=?", (cod,)).fetchone(): return cod

def nova_senha():
    """8 letras minúsculas e números, sem os que se confundem (l, 1, o, 0, i)."""
    return "".join(secrets.choice("abcdefghjkmnpqrstuvwxyz23456789") for _ in range(8))

def so_numeros(s): return "".join(ch for ch in str(s or "") if ch.isdigit())

def estado(conta):
    """ativa | vencida (ainda no prazo para reativar) | expirada | bloqueada"""
    if not conta["ativo"]: return "bloqueada"
    v = data(conta["vence"])
    if v is None: return "sem data"
    if hoje() <= v: return "ativa"
    if hoje() <= v + dt.timedelta(days=conta["reativar_dias"] or 0): return "vencida"
    return "expirada"

def resumo(conta, token=None):
    v = data(conta["vence"]); e = estado(conta)
    r = {"ok": True, "usuario": conta["usuario"], "nome": conta["nome"] or "", "sobrenome": conta["sobrenome"] or "", "estado": e, "premium": e == "ativa",
         "teste": bool(conta["teste"]), "servidor": (conta["servidor"] or "").strip(), "hoje": hoje().isoformat(),
         "vence": v.isoformat() if v else "", "reativar_ate": (v + dt.timedelta(days=conta["reativar_dias"] or 0)).isoformat() if v else ""}
    if token: r["token"] = token
    return r

falhas = {}
cadastros = {}  # ip → horários dos cadastros feitos pelo app (limite de 5 por dia por rede)
def bloqueado(ip):
    agora = time.time(); l = [t for t in falhas.get(ip, []) if agora - t < 900]; falhas[ip] = l
    return len(l) >= 10

# ---------------- páginas do painel ----------------
CSS = """<meta name=viewport content="width=device-width,initial-scale=1"><style>
body{margin:0;font-family:system-ui,sans-serif;background:#050816;color:#eef2ff;padding:20px}main{max-width:1150px}
h1{margin:0 0 14px}h2{font-size:17px;margin:22px 0 8px}a{color:#5aa8ff}
table{border-collapse:collapse;width:100%;font-size:14px}td,th{padding:8px;border-bottom:1px solid #243069;text-align:left;vertical-align:top}
form.box{background:#0e1538;border:1px solid #243069;border-radius:14px;padding:14px;display:flex;gap:8px;flex-wrap:wrap;align-items:end}
label{display:flex;flex-direction:column;font-size:12px;color:#9aa6d6;gap:4px}
input,select{font-size:15px;padding:8px;border-radius:8px;border:1px solid #243069;background:#050816;color:#eef2ff}
button{font-size:14px;font-weight:700;padding:9px 12px;border:0;border-radius:8px;background:linear-gradient(90deg,#5aa8ff,#b48cff);color:#050816;cursor:pointer}
button.sec{background:#243069;color:#eef2ff}.ativa{color:#52d6a8}.vencida{color:#ffd166}.expirada,.bloqueada,.sem{color:#ff6f8e}
.msg{padding:10px;border-radius:10px;background:#0e1538;margin-bottom:12px}
.senha{font-family:monospace;font-size:15px;letter-spacing:1px}.olho{padding:4px 8px;font-size:12px;margin-left:6px}
.destaque{outline:2px solid #52d6a8;border-radius:6px;padding:2px 4px}
.barra{display:flex;justify-content:space-between;align-items:end;gap:12px;flex-wrap:wrap}form.mini{display:flex;gap:8px;align-items:end}
.cod{font-family:'Segoe UI Light','Helvetica Neue',system-ui,sans-serif;font-weight:300;letter-spacing:3px;font-size:18px;color:#eef2ff}
.cod.g{font-size:38px;letter-spacing:6px;margin:4px 0 6px}.senha.g{font-size:20px}
.tag{background:#243069;border-radius:6px;padding:1px 6px;font-size:11px;color:#9aa6d6}
.dot{display:inline-block;width:10px;height:10px;border-radius:50%;margin-right:7px;vertical-align:middle}
.dot.verde{background:#52d6a8;box-shadow:0 0 8px #52d6a8}.dot.amarelo{background:#ffd166;box-shadow:0 0 8px #ffd166}
td.acoes{white-space:nowrap}td.acoes form{display:inline}a.btn{display:inline-block;padding:9px 12px;border-radius:8px;background:#243069;color:#eef2ff;text-decoration:none;font-weight:700;font-size:14px;margin-right:6px}
tr.sel td{background:#0e1538}
.com-painel main{margin-right:400px}
aside{position:fixed;top:0;right:0;bottom:0;width:380px;overflow:auto;background:#0b1130;border-left:1px solid #243069;padding:18px;box-sizing:border-box;box-shadow:-12px 0 40px #0008}
aside .topo{display:flex;justify-content:space-between;align-items:center}aside h2{margin:0}aside h3{font-size:15px;margin:16px 0 6px}
aside .fechar{font-size:20px;text-decoration:none;color:#9aa6d6}aside form{margin-top:10px}aside .status{margin:8px 0}
form.col{display:flex;flex-direction:column;gap:8px}form.col input,form.col select{width:100%;box-sizing:border-box}
.ap{padding:6px 0;border-bottom:1px solid #243069;font-size:13px}.info{color:#9aa6d6;font-size:12px}
button.perigo{background:#5a1f33;color:#ffd6df}
@media(max-width:900px){.com-painel main{margin-right:0}aside{position:static;width:auto;margin-top:16px}}</style>
<script>
function olho(b){var s=b.previousElementSibling,v=s.dataset.v==="1";s.textContent=v?"••••••":s.dataset.s;s.dataset.v=v?"0":"1";b.textContent=v?"👁 mostrar":"🙈 ocultar";}
function todas(m){document.querySelectorAll(".olho").forEach(function(b){var s=b.previousElementSibling;if((s.dataset.v==="1")!==m)olho(b);});}
</script>"""

def pagina(corpo, titulo="Painel LumeStarTV"):
    return f"<!doctype html><html lang=pt-BR><head><meta charset=utf-8><title>{titulo}</title>{CSS}</head><body>{corpo}</body></html>"
def e(s): return html.escape(str(s or ""))
def br(d):
    x = data(d)
    return x.strftime("%d/%m/%Y") if x else "sem data"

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
            return self.responder(200, self.lista(q.get("msg", ""), q.get("ver"), q.get("abrir")))
        if p.path == "/saude": return self.json(200, {"ok": True})
        self.responder(404, pagina("<h1>Não encontrado</h1>"))

    def lista(self, msg, mostrar=None, abrir=None):
        with db() as c:
            hist = c.execute("select * from historico order by id desc limit 300").fetchall()
            contas = c.execute("select * from conta order by criado desc").fetchall()
            dias_teste = config(c, "dias_teste", "1")
            aps = {}
            for a in c.execute("select * from aparelho order by visto desc"): aps.setdefault(a["conta_id"], []).append(a)
        def senha_html(k, grande=False):
            sv = decifra(k["senha_cifrada"]) if k["senha_cifrada"] else None
            if sv is None: return "<span class=senha style=color:#9aa6d6>não guardada · defina uma nova</span>"
            ver = mostrar == k["usuario"]
            return (f"<span class='senha{' destaque' if ver else ''}{' g' if grande else ''}' data-s='{e(sv)}' data-v={'1' if ver else '0'}>{e(sv) if ver else '••••••'}</span>"
                    f"<button type=button class='sec olho' onclick=olho(this)>{'🙈 ocultar' if ver else '👁 mostrar'}</button>")
        def bolinha(k):
            st = estado(k); ok = st == "ativa"
            rot = ("teste grátis" if k["teste"] else "ativo · com acesso") if ok else ("aguardando acesso" if st in ("vencida", "sem data") else st)
            return f"<span class='dot {'verde' if ok else 'amarelo'}'></span>{rot}"
        linhas = ""; painel = ""
        for k in contas:
            nome = (f"{k['nome'] or ''} {k['sobrenome'] or ''}").strip() or "—"
            zap = k["whatsapp"] or ""
            zap_html = f"<a href='https://wa.me/55{e(zap)}' target=_blank rel=noopener>{e(zap)}</a>" if zap else "—"
            linhas += f"""<tr{' class=sel' if str(k['id']) == str(abrir) else ''}><td><span class=cod>{e(k['usuario'])}</span><br>{e(nome)}{' <small class=tag>app</small>' if k['origem'] == 'app' else ''}</td>
              <td>{zap_html}</td><td>{senha_html(k)}</td><td>{bolinha(k)}</td><td>{br(k['vence'])}</td><td>{len(aps.get(k['id'], []))}/{MAX_APARELHOS}</td>
              <td class=acoes><a class=btn href='/admin?abrir={k['id']}'>Detalhes ›</a>
                <form method=post action=/admin/pagar><input type=hidden name=id value={k['id']}><button>+30 dias</button></form></td></tr>"""
            if str(k["id"]) == str(abrir):
                lista_ap = aps.get(k["id"], [])
                ap_html = "".join(f"<div class=ap>{e(a['nome'] or 'Aparelho')} · {e((a['visto'] or '')[:16].replace('T',' '))} "
                                  f"<form style=display:inline method=post action=/admin/aparelho><input type=hidden name=id value={a['id']}><input type=hidden name=volta value={k['id']}><button class=sec>remover</button></form></div>" for a in lista_ap) or "<div class=ap>Nenhum aparelho</div>"
                srv = (k["servidor"] or "").strip()
                painel = f"""<aside><div class=topo><h2>{e(nome)}</h2><a class=fechar href=/admin>✕</a></div>
                  <div class='cod g'>{e(k['usuario'])}</div><div>{senha_html(k, True)}</div>
                  <p class=status>Status serv: {bolinha(k)}</p>
                  <form method=post action=/admin/editar class=col><input type=hidden name=id value={k['id']}>
                    <label>Código (usuário)<input name=usuario value="{e(k['usuario'])}" required></label>
                    <label>Nome<input name=nome value="{e(k['nome'])}"></label>
                    <label>Sobrenome<input name=sobrenome value="{e(k['sobrenome'])}"></label>
                    <label>WhatsApp (DDD + número)<input name=whatsapp value="{e(k['whatsapp'])}" inputmode=numeric></label>
                    <label>Servidor deste usuário (oculto no app; vazio = padrão do app)<input name=servidor value="{e(srv)}" placeholder="ex.: 192.168.2.106:8080"></label>
                    <label>Vence<input type=date name=vence value={e(k['vence'])} required></label>
                    <label>Pago em<input type=date name=pago_em value={e(k['pago_em'])}></label>
                    <label>Dias p/ reativar<input type=number name=reativar_dias min=0 max=90 value={k['reativar_dias']}></label>
                    <label>Tipo<select name=teste><option value=1 {'selected' if k['teste'] else ''}>teste grátis</option><option value=0 {'' if k['teste'] else 'selected'}>assinatura</option></select></label>
                    <label>Situação<select name=ativo><option value=1 {'selected' if k['ativo'] else ''}>liberada</option><option value=0 {'' if k['ativo'] else 'selected'}>bloqueada</option></select></label>
                    <label>Nova senha<input name=senha placeholder="(manter a atual)"></label>
                    <button>Salvar alterações</button></form>
                  <form method=post action=/admin/pagar><input type=hidden name=id value={k['id']}><input type=hidden name=volta value={k['id']}><button>Pagamento recebido: +30 dias</button></form>
                  <h3>Aparelhos ({len(lista_ap)}/{MAX_APARELHOS})</h3>{ap_html}
                  <p class=info>Criado em {e((k['criado'] or '')[:16].replace('T', ' '))}{' pelo app' if k['origem'] == 'app' else ''}</p>
                  <form method=post action=/admin/excluir onsubmit="return confirm('Excluir a conta {e(k['usuario'])}? Os aparelhos dela também saem. Isso não tem como desfazer.')"><input type=hidden name=id value={k['id']}><button class=perigo>Excluir conta</button></form>
                </aside>"""
        return pagina(f"""<div class='{'com-painel' if painel else ''}'><main>
          <div class=barra><h1>Painel LumeStarTV</h1>
            <form method=post action=/admin/config class=mini><label>Dias de teste grátis (novo cadastro pelo app)<input type=number name=dias_teste min=0 max=30 value={e(dias_teste)} style=width:70px></label><button class=sec>Salvar</button></form></div>
          {f'<div class=msg>{e(msg)}</div>' if msg else ''}
          <h2>Nova conta pelo painel</h2><form class=box method=post action=/admin/nova>
          <label>Código (vazio = automático)<input name=usuario></label><label>Senha (vazio = automática)<input name=senha></label>
          <label>Nome<input name=nome></label><label>Sobrenome<input name=sobrenome></label><label>WhatsApp<input name=whatsapp inputmode=numeric></label>
          <label>Vence<input type=date name=vence value={(hoje()+dt.timedelta(days=30)).isoformat()} required></label>
          <button>Criar conta</button></form>
          <h2>Contas ({len(contas)}) <button type=button class=sec onclick=todas(true)>👁 mostrar todas as senhas</button> <button type=button class=sec onclick=todas(false)>🙈 ocultar todas</button></h2>
          <table><tr><th>Código / nome</th><th>WhatsApp</th><th>Senha</th><th>Status serv</th><th>Vence</th><th>Aparelhos</th><th></th></tr>{linhas or "<tr><td colspan=7>Nenhuma conta ainda.</td></tr>"}</table>
          <h2>Histórico de cadastro ({len(hist)}{'+' if len(hist) == 300 else ''})</h2>
          <form method=post action=/admin/limpar-historico onsubmit="return confirm('Apagar todo o histórico? As contas não são apagadas.')"><button class=sec>Limpar histórico</button></form>
          <table><tr><th>Quando</th><th>O que</th><th>Conta</th><th>Detalhe</th></tr>{"".join(f"<tr><td>{e(h['quando'].replace('T', ' '))}</td><td>{e(h['acao'])}</td><td>{e(h['usuario'])}</td><td>{e(h['detalhe'])}</td></tr>" for h in hist) or "<tr><td colspan=4>Nada registrado ainda.</td></tr>"}</table>
          <p><form method=post action=/admin/sair style=display:inline><button class=sec>Sair do painel</button></form>
          <form method=post action=/admin/parar style=display:inline onsubmit="return confirm('Parar o servidor? Os aparelhos ligados ao app perdem a conexão até ligar de novo.')"><button class=sec>Parar servidor</button></form></p>
          </main>{painel}</div>""")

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
        msg = "Salvo."; ver = ""; abrir = f.get("volta") or ""
        with trava, db() as c:
            if p == "/admin/sair": c.execute("delete from sessao"); return self.ir("/admin", "painel=; Max-Age=0; Path=/")
            elif p == "/admin/parar":
                self.responder(200, pagina("<h1>Painel LumeStarTV</h1><p>Servidor parado. Pode fechar esta aba.</p>"))
                threading.Timer(0.3, lambda: os._exit(0)).start()
                return
            elif p == "/admin/config":
                d_t = max(0, min(30, int(so_numeros(f.get("dias_teste")) or 0)))
                c.execute("insert or replace into config values('dias_teste',?)", (str(d_t),))
                registrar(c, "Configuração", "", f"dias de teste grátis para novo cadastro: {d_t}"); msg = f"Novo cadastro pelo app ganha {d_t} dia(s) de teste."
            elif p == "/admin/nova":
                u = (f.get("usuario") or "").strip().lower() or novo_codigo(c); s = (f.get("senha") or "").strip() or nova_senha()
                if data(f.get("vence")) is None: msg = "Informe a data de vencimento."
                else:
                  try:
                      criar_conta(c, u, s, f.get("nome", "").strip(), f["vence"], f.get("sobrenome", "").strip(), so_numeros(f.get("whatsapp")))
                      msg = f"Conta criada: código {u}."; ver = u; abrir = c.execute("select id from conta where usuario=?", (u,)).fetchone()["id"]
                  except sqlite3.IntegrityError: msg = "Esse código já existe."
            elif p == "/admin/editar":
                antes = c.execute("select * from conta where id=?", (int(f["id"]),)).fetchone(); abrir = antes["id"]
                novo_u = (f.get("usuario") or antes["usuario"]).strip().lower()
                if data(f.get("vence")) is None: msg = "Informe a data de vencimento. Nada foi salvo."
                elif novo_u != antes["usuario"] and c.execute("select 1 from conta where usuario=? and id<>?", (novo_u, antes["id"])).fetchone():
                    msg = f"O código {novo_u} já existe. Nada foi salvo."
                else:
                    novo = {"usuario": novo_u, "nome": f.get("nome", "").strip(), "sobrenome": f.get("sobrenome", "").strip(),
                            "whatsapp": so_numeros(f.get("whatsapp")), "servidor": f.get("servidor", "").strip().rstrip("/"),
                            "vence": f["vence"], "pago_em": f.get("pago_em") or None, "reativar_dias": int(f.get("reativar_dias") or 0),
                            "teste": int(f.get("teste", "0")), "ativo": int(f.get("ativo", "1"))}
                    nomes = {"usuario": "código", "nome": "nome", "sobrenome": "sobrenome", "whatsapp": "WhatsApp", "servidor": "servidor",
                             "vence": "vencimento", "pago_em": "pagamento", "reativar_dias": "prazo de reativação", "teste": "tipo", "ativo": "situação"}
                    mud = [f"{nomes[k]} {antes[k] if antes[k] not in (None, '') else '—'} → {v if v not in (None, '') else '—'}"
                           for k, v in novo.items() if (antes[k] if antes[k] is not None else "") != (v if v is not None else "")]
                    c.execute("update conta set " + ", ".join(k + "=?" for k in novo) + " where id=?", (*novo.values(), antes["id"]))
                    if f.get("senha"):
                        h, sal = hash_senha(f["senha"]); c.execute("update conta set hash=?, sal=?, senha_cifrada=? where id=?", (h, sal, cifra(f["senha"]), antes["id"]))
                        c.execute("delete from aparelho where conta_id=?", (antes["id"],)); msg = "Salvo. Senha trocada: os aparelhos precisam entrar de novo."
                        mud.append("senha trocada"); ver = novo_u
                    if mud: registrar(c, "Conta alterada", novo_u, "; ".join(mud))
            elif p == "/admin/pagar":
                k = c.execute("select * from conta where id=?", (int(f["id"]),)).fetchone(); abrir = abrir or (k["id"] if f.get("volta") else "")
                base = max(data(k["vence"]) or hoje(), hoje())
                c.execute("update conta set vence=?, pago_em=?, ativo=1, teste=0 where id=?", ((base + dt.timedelta(days=30)).isoformat(), hoje().isoformat(), k["id"]))
                msg = f"Pagamento registrado: {k['usuario']} vence em {br((base + dt.timedelta(days=30)).isoformat())}."
                registrar(c, "Pagamento recebido", k["usuario"], f"+30 dias · vence {(base + dt.timedelta(days=30)).isoformat()}")
            elif p == "/admin/aparelho":
                a = c.execute("select aparelho.nome, conta.usuario from aparelho join conta on conta.id=aparelho.conta_id where aparelho.id=?", (int(f["id"]),)).fetchone()
                c.execute("delete from aparelho where id=?", (int(f["id"]),)); msg = "Aparelho removido."
                if a: registrar(c, "Aparelho removido pelo painel", a["usuario"], a["nome"] or "")
            elif p == "/admin/limpar-historico":
                c.execute("delete from historico"); msg = "Histórico apagado. As contas continuam como estavam."
            elif p == "/admin/excluir":
                k = c.execute("select usuario from conta where id=?", (int(f["id"]),)).fetchone()
                if k:
                    c.execute("delete from aparelho where conta_id=?", (int(f["id"]),))
                    c.execute("delete from conta where id=?", (int(f["id"]),))
                    registrar(c, "Conta excluída", k["usuario"], "removida pelo painel")
                    msg = f"Conta {k['usuario']} excluída."
        self.ir("/admin?msg=" + urllib.parse.quote(msg) + ("&ver=" + urllib.parse.quote(ver) if ver else "") + (f"&abrir={abrir}" if abrir else ""))

    def api(self, p):
        try: d = json.loads(self.corpo() or "{}")
        except Exception: return self.json(400, {"ok": False, "erro": "Pedido inválido."})
        ip = self.client_address[0]
        with trava, db() as c:
            if p == "/api/entrar":
                if bloqueado(ip): return self.json(429, {"ok": False, "erro": "Muitas tentativas. Espere 15 minutos."})
                k = c.execute("select * from conta where usuario=?", (str(d.get("usuario", "")).strip().lower(),)).fetchone()
                if not k or not confere(str(d.get("senha", "")), k["hash"], k["sal"]):
                    falhas.setdefault(ip, []).append(time.time())
                    registrar(c, "Senha errada no app", str(d.get("usuario", "")).strip().lower()[:40], f"{str(d.get('nome', ''))[:60]} · {ip}")
                    return self.json(401, {"ok": False, "erro": "Usuário ou senha errados."})
                ap = str(d.get("aparelho", ""))[:64] or secrets.token_hex(8)
                ja = c.execute("select id from aparelho where conta_id=? and aparelho=?", (k["id"], ap)).fetchone()
                n = c.execute("select count(*) from aparelho where conta_id=?", (k["id"],)).fetchone()[0]
                if not ja and n >= MAX_APARELHOS:
                    registrar(c, "Aparelho recusado (limite)", k["usuario"], str(d.get("nome", ""))[:60])
                    return self.json(403, {"ok": False, "erro": f"Esta conta já está em {MAX_APARELHOS} aparelhos. Saia da conta em um deles ou peça para liberar."})
                tok = secrets.token_urlsafe(32); agora = dt.datetime.now().isoformat(timespec="seconds")
                if ja: c.execute("update aparelho set token=?, nome=?, visto=? where id=?", (tok, str(d.get("nome", ""))[:60], agora, ja["id"]))
                else: c.execute("insert into aparelho(conta_id,aparelho,nome,token,visto) values(?,?,?,?,?)", (k["id"], ap, str(d.get("nome", ""))[:60], tok, agora))
                registrar(c, "Entrou no app", k["usuario"], f"{str(d.get('nome', ''))[:60]}{' (novo aparelho)' if not ja else ''} · {estado(k)}")
                return self.json(200, resumo(k, tok))
            if p == "/api/cadastrar":
                agora = time.time(); l = [t for t in cadastros.get(ip, []) if agora - t < 86400]; cadastros[ip] = l
                if len(l) >= 5: return self.json(429, {"ok": False, "erro": "Muitos cadastros por esta rede hoje. Tente amanhã ou fale com o suporte."})
                nome = str(d.get("nome_pessoa", "")).strip()[:40]; sobrenome = str(d.get("sobrenome", "")).strip()[:60]
                zap = so_numeros(d.get("whatsapp"))[:13]; ap = str(d.get("aparelho", ""))[:64]
                if len(nome) < 2 or len(sobrenome) < 2: return self.json(400, {"ok": False, "erro": "Preencha nome e sobrenome."})
                if len(zap) < 10: return self.json(400, {"ok": False, "erro": "WhatsApp com DDD, só números (ex.: 22999998888)."})
                if ap and c.execute("select 1 from conta where aparelho_cad=?", (ap,)).fetchone():
                    return self.json(409, {"ok": False, "erro": "Este aparelho já fez um cadastro. Entre com o seu código e senha; se perdeu, fale com o suporte."})
                cod = novo_codigo(c); senha = nova_senha(); dias = int(config(c, "dias_teste", "1") or 0)
                criar_conta(c, cod, senha, nome, (hoje() + dt.timedelta(days=dias)).isoformat(), sobrenome, zap, teste=1, origem="app", aparelho_cad=ap or None, pago=False)
                k = c.execute("select * from conta where usuario=?", (cod,)).fetchone()
                tok = secrets.token_urlsafe(32)
                c.execute("insert into aparelho(conta_id,aparelho,nome,token,visto) values(?,?,?,?,?)",
                          (k["id"], ap or secrets.token_hex(8), str(d.get("nome", ""))[:60], tok, dt.datetime.now().isoformat(timespec="seconds")))
                cadastros[ip].append(agora)
                r = resumo(k, tok); r["senha"] = senha
                return self.json(200, r)
            a = c.execute("select * from aparelho where token=?", (str(d.get("token", "")),)).fetchone()
            if not a: return self.json(401, {"ok": False, "erro": "Sessão encerrada. Entre de novo."})
            if p == "/api/sair":
                k = c.execute("select usuario from conta where id=?", (a["conta_id"],)).fetchone()
                c.execute("delete from aparelho where id=?", (a["id"],)); registrar(c, "Saiu da conta no app", k["usuario"] if k else "", a["nome"] or "")
                return self.json(200, {"ok": True})
            if p == "/api/estado":
                c.execute("update aparelho set visto=? where id=?", (dt.datetime.now().isoformat(timespec="seconds"), a["id"]))
                k = c.execute("select * from conta where id=?", (a["conta_id"],)).fetchone()
                return self.json(200, resumo(k))
        self.json(404, {"ok": False})

if __name__ == "__main__":
    iniciar()
    try:
        servidor = ThreadingHTTPServer(("0.0.0.0", PORTA), H)
    except OSError:
        # já tem um painel rodando nessa porta (ex.: aberto na hora de ligar o PC); não derruba o outro, só sai em silêncio.
        print(f"Já tem um painel na porta {PORTA}. Não abri outro — use o que já está rodando.")
        raise SystemExit(0)
    print(f"Painel LumeStarTV em http://0.0.0.0:{PORTA}/admin  (banco: {BANCO})")
    servidor.serve_forever()
