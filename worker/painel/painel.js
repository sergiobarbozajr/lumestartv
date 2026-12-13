/**
 * Painel de contas do LumeStarTV na Cloudflare (Workers + D1): mesma API e mesmas telas do painel.py,
 * mas sempre no ar, com HTTPS, sem depender do computador de casa.
 *
 * API do app: POST /api/entrar, /api/cadastrar, /api/estado, /api/sair, /api/versao (JSON)
 *             GET  /app/apk (a atualização, só com o bilhete que /api/versao entrega a um aparelho liberado)
 * Painel:     /admin
 *
 * Servidores: o painel guarda a lista de servidores e qual está ativo. Conta no "padrão" segue o ativo; conta com
 * servidor escolhido fica nele. O app recebe isso sozinho (o cliente nunca vê nem digita endereço).
 * Atualização: o repositório é privado, então o APK publicado fica guardado aqui (KV, em partes) e só sai para o
 * aparelho que se identificou com o seu código + chave e está liberado no painel.
 *
 * Senhas: PBKDF2-SHA256 com sal (o plano grátis limita o tempo de processador, por isso 10 mil rodadas, com
 * limite de tentativas por endereço). A senha do cliente também fica cifrada (chave em config.chave_cifra,
 * a mesma do painel.chave antigo) para o administrador poder ver.
 */
const MAX_APARELHOS = 3;
const ITER = 10000;
const enc = new TextEncoder();

// ---------------- utilidades ----------------
const hex = b => [...new Uint8Array(b)].map(x => x.toString(16).padStart(2, "0")).join("");
const unhex = h => new Uint8Array((h.match(/../g) || []).map(x => parseInt(x, 16)));
const aleatorio = n => crypto.getRandomValues(new Uint8Array(n));
const token = () => btoa(String.fromCharCode(...aleatorio(32))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
function igual(a, b) { if (a.length !== b.length) return false; let r = 0; for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i); return r === 0; }
const soNumeros = s => String(s ?? "").replace(/\D/g, "");
const e = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

// datas no horário de Brasília (o painel antigo usava a data do computador de casa)
const hoje = () => new Intl.DateTimeFormat("en-CA", { timeZone: "America/Sao_Paulo" }).format(new Date());
const agora = () => new Intl.DateTimeFormat("sv-SE", { timeZone: "America/Sao_Paulo", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit" }).format(new Date()).replace(" ", "T");
function data(t) { t = String(t ?? "").trim(); return /^\d{4}-\d{2}-\d{2}$/.test(t) && !isNaN(Date.parse(t + "T12:00:00Z")) ? t : null; }
function somaDias(iso, n) { const d = new Date(iso + "T12:00:00Z"); d.setUTCDate(d.getUTCDate() + n); return d.toISOString().slice(0, 10); }
const br = d => { const x = data(d); return x ? x.split("-").reverse().join("/") : "sem data"; };

async function hashSenha(s, sal) {
  sal = sal || hex(aleatorio(16));
  const k = await crypto.subtle.importKey("raw", enc.encode(s), "PBKDF2", false, ["deriveBits"]);
  const b = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt: unhex(sal), iterations: ITER }, k, 256);
  return ["w1$" + hex(b), sal];
}
async function confere(s, h, sal) { if (!h || !h.startsWith("w1$") || !sal) return false; const [x] = await hashSenha(s, sal); return igual(x, h); }

// cifra igual à do painel.py (HMAC-SHA256 em modo fluxo + selo de 8 bytes), para as senhas migradas continuarem legíveis
async function hmac(chave, dados) { const k = await crypto.subtle.importKey("raw", chave, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]); return new Uint8Array(await crypto.subtle.sign("HMAC", k, dados)); }
const junta = (...l) => { const o = new Uint8Array(l.reduce((a, x) => a + x.length, 0)); let p = 0; for (const x of l) { o.set(x, p); p += x.length; } return o; };
async function fluxo(k, nonce, n) { let out = new Uint8Array(0), i = 0; while (out.length < n) { const c = new Uint8Array(4); new DataView(c.buffer).setUint32(0, i++); out = junta(out, await hmac(k, junta(nonce, c))); } return out.slice(0, n); }
async function chaveCifra(db) {
  let k = await config(db, "chave_cifra", "");
  if (!k) { k = hex(aleatorio(32)); await db.prepare("insert or ignore into config values('chave_cifra',?)").bind(k).run(); k = await config(db, "chave_cifra", k); }
  return unhex(k);
}
async function cifra(db, texto) {
  const k = await chaveCifra(db), nonce = aleatorio(16), b = enc.encode(texto), f = await fluxo(k, nonce, b.length);
  const ct = b.map((x, i) => x ^ f[i]); const tag = (await hmac(k, junta(nonce, ct))).slice(0, 8);
  return hex(junta(nonce, tag, ct));
}
async function decifra(db, h) {
  try {
    const k = await chaveCifra(db), raw = unhex(h), nonce = raw.slice(0, 16), tag = raw.slice(16, 24), ct = raw.slice(24);
    if (!igual(hex(tag), hex((await hmac(k, junta(nonce, ct))).slice(0, 8)))) return null;
    const f = await fluxo(k, nonce, ct.length); return new TextDecoder().decode(ct.map((x, i) => x ^ f[i]));
  } catch { return null; }
}

// ---------------- banco ----------------
const um = (db, sql, ...p) => db.prepare(sql).bind(...p).first();
const todos = async (db, sql, ...p) => (await db.prepare(sql).bind(...p).all()).results || [];
const roda = (db, sql, ...p) => db.prepare(sql).bind(...p).run();
async function config(db, chave, padrao = "") { const r = await um(db, "select valor from config where chave=?", chave); return r ? r.valor : padrao; }
const registrar = (db, acao, usuario = "", detalhe = "") => roda(db, "insert into historico(quando,acao,usuario,detalhe) values(?,?,?,?)", agora(), acao, usuario, String(detalhe).slice(0, 300));

// ---------------- Mestres IPTV (por conta) ----------------
/** Lista dos 3 Mestres IPTV da conta: [{nome,url,usuario,senha,reservas}] (vazios quando não há). reservas: outros endereços do mesmo servidor, em ordem. */
async function mestres(db, k) {
  let l = [];
  try { if (k && k.iptv) l = JSON.parse(await decifra(db, k.iptv) || "[]"); } catch (e) { l = []; }
  return [0, 1, 2].map(i => ({ nome: "", url: "", usuario: "", senha: "", reservas: [], ...(l[i] || {}) }));
}
/** Resposta ao app com os Mestres preenchidos (só os completos). */
async function comMestres(db, k, r) {
  r.iptv = (await mestres(db, k)).map((m, i) => m.url && m.usuario ? { nome: m.nome || `Mestre IPTV ${i + 1}`, url: m.url, usuario: m.usuario, senha: m.senha, reservas: m.reservas || [] } : {});
  return r;
}

// ---------------- servidores ----------------
async function servidores(db) { return await todos(db, "select * from servidor order by id"); }
/** Endereço do servidor ativo ("" = este painel na nuvem). */
async function servidorAtivo(db) {
  const id = await config(db, "servidor_ativo", "");
  if (!id) return "";
  const r = await um(db, "select endereco from servidor where id=?", parseInt(id));
  return r ? r.endereco : "";
}

async function criarConta(db, usuario, senha, nome, vence, sobrenome = "", whatsapp = "", teste = 0, origem = "painel", aparelhoCad = null, pago = true) {
  const [h, sal] = await hashSenha(senha);
  await roda(db, "insert into conta(usuario,hash,sal,nome,vence,pago_em,criado,senha_cifrada,sobrenome,whatsapp,teste,origem,aparelho_cad) values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
    usuario.trim().toLowerCase(), h, sal, nome, vence, pago ? hoje() : null, agora(), await cifra(db, senha), sobrenome, whatsapp, teste, origem, aparelhoCad);
  await registrar(db, "Conta criada" + (origem === "app" ? " pelo app (teste grátis)" : ""), usuario.trim().toLowerCase(),
    `${(nome + " " + (sobrenome || "")).trim() || "—"}${whatsapp ? " · WhatsApp " + whatsapp : ""} · vence ${vence}`);
}
async function novoCodigo(db) { for (;;) { const c = String(1000000 + (crypto.getRandomValues(new Uint32Array(1))[0] % 9000000)); if (!await um(db, "select 1 as x from conta where usuario=?", c)) return c; } }
function novaSenha() { const a = "abcdefghjkmnpqrstuvwxyz23456789"; return [...aleatorio(8)].map(x => a[x % a.length]).join(""); }

function estado(k) {
  if (!k.ativo) return "bloqueada";
  const v = data(k.vence); if (!v) return "sem data";
  const h = hoje();
  if (h <= v) return "ativa";
  if (h <= somaDias(v, k.reativar_dias || 0)) return "vencida";
  return "expirada";
}
let anuncioFull = true, anuncioLite = false; // Fase 1: flags da regra de anúncio por nível (a regra entra na Fase 3)
let youtubeLigado = true; // liga/desliga remoto da troca do YouTube para o yout-ube (lido a cada pedido em api())
function resumo(k, tok, ativo = "") {
  const recursos = { baixar: k.pode_baixar !== 0, baixar4k: k.pode_4k !== 0, youtube: youtubeLigado, anuncios_full: anuncioFull, anuncios_lite: anuncioLite };
  const v = data(k.vence), st = estado(k);
  const r = { ok: true, usuario: k.usuario, nome: k.nome || "", sobrenome: k.sobrenome || "", estado: st, premium: st === "ativa",
    teste: !!k.teste, plano: k.teste ? "" : (k.plano || "Premium"), servidor: (k.servidor || "").trim() || ativo, hoje: hoje(), vence: v || "", reativar_ate: v ? somaDias(v, k.reativar_dias || 0) : "" };
  r.recursos = recursos;
  if (tok) r.token = tok;
  return r;
}

// limite de tentativas por endereço (o painel.py guardava em memória; aqui fica no banco)
async function contar(db, ip, tipo, janelaS) { const r = await um(db, "select count(*) as n from tentativa where ip=? and tipo=? and quando>?", ip, tipo, Math.floor(Date.now() / 1000) - janelaS); return r ? r.n : 0; }
const anotar = (db, ip, tipo) => roda(db, "insert into tentativa values(?,?,?)", ip, tipo, Math.floor(Date.now() / 1000));
const bloqueado = async (db, ip) => (await contar(db, ip, "falha", 900)) >= 10;

// ---------------- respostas ----------------
const SEG = { "Cache-Control": "no-store", "X-Frame-Options": "DENY", "X-Content-Type-Options": "nosniff", "Referrer-Policy": "no-referrer" };
const json = (cod, o) => new Response(JSON.stringify(o), { status: cod, headers: { "Content-Type": "application/json; charset=utf-8", ...SEG } });
const html = (cod, corpo) => new Response(corpo, { status: cod, headers: { "Content-Type": "text/html; charset=utf-8", ...SEG } });
function ir(para, cookie) { const h = new Headers({ Location: para, ...SEG }); if (cookie) h.append("Set-Cookie", cookie); return new Response(null, { status: 303, headers: h }); }

const CSS = `<meta name=viewport content="width=device-width,initial-scale=1"><style>
body{margin:0;font-family:system-ui,sans-serif;background:#050816;color:#eef2ff;padding:20px}main{max-width:1150px}
h1{margin:0 0 14px}label.chk{display:flex;gap:8px;align-items:center;font-size:14px}label.chk input{width:auto}fieldset.mestres{border:1px solid #243069;border-radius:10px;padding:8px 10px;margin:6px 0}fieldset.mestres legend{color:#9aa6d6;font-size:13px}.mestre{border-top:1px solid #1a2350;padding-top:6px;margin-top:6px}h2{font-size:17px;margin:22px 0 8px}a{color:#5aa8ff}
table{border-collapse:collapse;width:100%;font-size:14px}td,th{padding:8px;border-bottom:1px solid #243069;text-align:left;vertical-align:top}
form.box{background:#0e1538;border:1px solid #243069;border-radius:14px;padding:14px;display:flex;gap:8px;flex-wrap:wrap;align-items:end}
label{display:flex;flex-direction:column;font-size:12px;color:#9aa6d6;gap:4px}
input,select{font-size:15px;padding:8px;border-radius:8px;border:1px solid #243069;background:#050816;color:#eef2ff}
button{font-size:14px;font-weight:700;padding:9px 12px;border:0;border-radius:8px;background:linear-gradient(90deg,#5aa8ff,#b48cff);color:#050816;cursor:pointer}
button.sec{background:#243069;color:#eef2ff}
.msg{padding:10px;border-radius:10px;background:#0e1538;margin-bottom:12px}
.senha{font-family:monospace;font-size:15px;letter-spacing:1px}.olho{padding:4px 8px;font-size:12px;margin-left:6px}
.destaque{outline:2px solid #52d6a8;border-radius:6px;padding:2px 4px}
.barra{display:flex;justify-content:space-between;align-items:end;gap:12px;flex-wrap:wrap}form.mini{display:flex;gap:8px;align-items:end}
.cod{font-family:'Segoe UI Light','Helvetica Neue',system-ui,sans-serif;font-weight:300;letter-spacing:3px;font-size:18px;color:#eef2ff}
.cod.g{font-size:38px;letter-spacing:6px;margin:4px 0 6px}.senha.g{font-size:20px}
.tag{background:#243069;border-radius:6px;padding:1px 6px;font-size:11px;color:#9aa6d6}
.dot{display:inline-block;width:10px;height:10px;border-radius:50%;margin-right:7px;vertical-align:middle}
.dot.verde{background:#52d6a8;box-shadow:0 0 8px #52d6a8}.dot.amarelo{background:#ffd166;box-shadow:0 0 8px #ffd166}.dot.vermelho{background:#ff6f8e;box-shadow:0 0 8px #ff6f8e}
td.acoes{white-space:nowrap}td.acoes form{display:inline}a.btn{display:inline-block;padding:9px 12px;border-radius:8px;background:#243069;color:#eef2ff;text-decoration:none;font-weight:700;font-size:14px;margin-right:6px}
tr.sel td{background:#0e1538}.com-painel main{margin-right:400px}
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
</script>`;
const pagina = (corpo, titulo = "Painel LumeStarTV") => `<!doctype html><html lang=pt-BR><head><meta charset=utf-8><title>${titulo}</title>${CSS}</head><body>${corpo}</body></html>`;

async function adminOk(db, req) {
  const ck = req.headers.get("Cookie") || "";
  const tok = (ck.split(/;\s*/).find(p => p.startsWith("painel=")) || "").slice(7);
  if (!tok) return false;
  const r = await um(db, "select criado from sessao where token=?", tok);
  return !!(r && Date.now() / 1000 - r.criado < 12 * 3600);
}

async function lista(db, msg, mostrar, abrir) {
  const hist = await todos(db, "select * from historico order by id desc limit 300");
  const contas = await todos(db, "select * from conta order by criado desc");
  const osKey = await config(db, "opensubtitles", "");
  const diasTeste = await config(db, "dias_teste", "1");
  const pedidos = await todos(db, "select recuperacao.id as id, recuperacao.quando as quando, recuperacao.aparelho as ap, conta.usuario as usuario, conta.nome as nome, conta.sobrenome as sobrenome, conta.whatsapp as zap from recuperacao join conta on conta.id=recuperacao.conta_id where recuperacao.enviado is null order by recuperacao.id desc");
  const aps = {};
  for (const a of await todos(db, "select * from aparelho order by visto desc")) (aps[a.conta_id] ||= []).push(a);
  const srvs = await servidores(db), ativoId = await config(db, "servidor_ativo", "");
  const nomeSrv = end => { if (!end) return "padrão (segue o ativo)"; const x = srvs.find(v => v.endereco === end); return x ? x.nome : "outro endereço"; };
  const inst = await todos(db, "select * from instalacao order by visto desc limit 200");
  const appV = await config(db, "app_versao", ""), appPara = await config(db, "app_para", "todos");
  const senhaHtml = async (k, grande = false) => {
    const sv = k.senha_cifrada ? await decifra(db, k.senha_cifrada) : null;
    if (sv == null) return "<span class=senha style=color:#9aa6d6>não guardada · defina uma nova</span>";
    const ver = mostrar === k.usuario;
    return `<span class='senha${ver ? " destaque" : ""}${grande ? " g" : ""}' data-s='${e(sv)}' data-v=${ver ? "1" : "0"}>${ver ? e(sv) : "••••••"}</span>` +
      `<button type=button class='sec olho' onclick=olho(this)>${ver ? "🙈 ocultar" : "👁 mostrar"}</button>`;
  };
  const bolinha = k => {
    const st = estado(k), ok = st === "ativa";
    const rot = ok ? (k.teste ? "teste grátis" : `${e(k.plano || "Premium")} · com acesso`) : (st === "vencida" || st === "sem data" ? "aguardando acesso" : st);
    return `<span class='dot ${ok ? "verde" : "amarelo"}'></span>${rot}`;
  };
  const estInst = i => i.chave_nova ? "<span class='dot amarelo'></span>chave nova aguardando" : i.liberado === 0 ? "<span class='dot vermelho'></span>bloqueado" : i.liberado === 2 ? "<span class='dot verde'></span>marcado" : "<span class='dot verde'></span>normal";
  let linhas = "", painel = "";
  for (const k of contas) {
    const nome = `${k.nome || ""} ${k.sobrenome || ""}`.trim() || "—";
    const zap = k.whatsapp || "";
    const zapHtml = zap ? `<a href='https://wa.me/55${e(zap)}' target=_blank rel=noopener>${e(zap)}</a>` : "—";
    const lap = aps[k.id] || [];
    linhas += `<tr${String(k.id) === String(abrir) ? " class=sel" : ""}><td><span class=cod>${e(k.usuario)}</span><br>${e(nome)}${k.origem === "app" ? " <small class=tag>app</small>" : ""}</td>
      <td>${zapHtml}</td><td>${await senhaHtml(k)}</td><td>${bolinha(k)}</td><td>${br(k.vence)}</td><td>${lap.length}/${MAX_APARELHOS}</td>
      <td class=acoes><a class=btn href='/admin?abrir=${k.id}'>Detalhes ›</a>
        <form method=post action=/admin/pagar><input type=hidden name=id value=${k.id}><button>+30 dias</button></form></td></tr>`;
    if (String(k.id) === String(abrir)) {
      const apHtml = lap.map(a => `<div class=ap>${e(a.nome || "Aparelho")} · ${e((a.visto || "").slice(0, 16).replace("T", " "))} <form style=display:inline method=post action=/admin/aparelho><input type=hidden name=id value=${a.id}><input type=hidden name=volta value=${k.id}><button class=sec>remover</button></form></div>`).join("") || "<div class=ap>Nenhum aparelho</div>";
      painel = `<aside><div class=topo><h2>${e(nome)}</h2><a class=fechar href=/admin>✕</a></div>
        <div class='cod g'>${e(k.usuario)}</div><div>${await senhaHtml(k, true)}</div>
        <p class=status>Status serv: ${bolinha(k)} · servidor: ${e(nomeSrv((k.servidor || "").trim()))}</p>
        <form method=post action=/admin/editar class=col><input type=hidden name=id value=${k.id}>
          <label>Código (usuário)<input name=usuario value="${e(k.usuario)}" required></label>
          <label>Nome<input name=nome value="${e(k.nome)}"></label>
          <label>Sobrenome<input name=sobrenome value="${e(k.sobrenome)}"></label>
          <label>WhatsApp (DDD + número)<input name=whatsapp value="${e(k.whatsapp)}" inputmode=numeric></label>
          <label>Servidor deste usuário (o app recebe sozinho; o cliente não vê)<select name=servidor>
            <option value="">Padrão: segue o servidor ativo</option>
            ${srvs.map(v => `<option value="${e(v.endereco)}" ${(k.servidor || "").trim() === v.endereco ? "selected" : ""}>${e(v.nome)}</option>`).join("")}
            ${k.servidor && !srvs.some(v => v.endereco === k.servidor.trim()) ? `<option value="${e(k.servidor.trim())}" selected>Endereço antigo (não cadastrado)</option>` : ""}</select></label>
          <input type=hidden name=recursos_form value=1>
          <label class=chk><input type=checkbox name=pode_baixar value=1 ${k.pode_baixar !== 0 ? "checked" : ""}> Pode baixar filmes</label>
          <label class=chk><input type=checkbox name=pode_4k value=1 ${k.pode_4k !== 0 ? "checked" : ""}> Pode baixar em 4K</label>
          ${await (async () => { const sy = await um(db, "select atualizado,aparelho,length(diario) as t from sincronia where conta_id=?", k.id); return `<p class=info>Sincronização: ${sy ? `última ${e((sy.atualizado || "").replace("T", " ").slice(0, 16))} (${e(sy.aparelho || "aparelho")})` : "ainda não sincronizou"}</p>`; })()}
          <fieldset class=mestres><legend>Mestres IPTV (o app do cliente recebe sozinho)</legend>
            ${(await mestres(db, k)).map((m, i) => `<div class=mestre><b>Mestre IPTV ${i + 1}</b>
              <label>Nome<input name=iptv_nome_${i} value="${e(m.nome)}" placeholder="Mestre IPTV ${i + 1}"></label>
              <label>URL<input name=iptv_url_${i} value="${e(m.url)}" placeholder="http://servidor:porta" autocomplete=off></label>
              <label>Usuário<input name=iptv_usuario_${i} value="${e(m.usuario)}" autocomplete=off></label>
              <label>Senha<input name=iptv_senha_${i} type=password value="${e(m.senha)}" autocomplete=new-password onfocus="this.type='text'" onblur="this.type='password'"></label>
              <label>Servidores de reserva (um por linha, em ordem)<textarea name=iptv_reservas_${i} rows=3 placeholder="http://reserva1:porta&#10;http://reserva2:porta" autocomplete=off>${e((m.reservas || []).join("\n"))}</textarea></label></div>`).join("")}
            <p class=info>Reservas: se o endereço principal não responder, o app tenta os de reserva na ordem e fica no que funcionar (endereços curtos que redirecionam também valem). Usuário e senha são os mesmos. Os endereços ficam só aqui no painel, nunca no código do app.</p>
            <p class=info>Deixe URL e usuário vazios para tirar um Mestre. O cliente pode trocar no app; ao mudar aqui, o app recebe de novo.</p></fieldset>
          <label>Vence<input type=date name=vence value=${e(k.vence)} required></label>
          <label>Pago em<input type=date name=pago_em value=${e(k.pago_em)}></label>
          <label>Dias p/ reativar<input type=number name=reativar_dias min=0 max=90 value=${k.reativar_dias ?? 0}></label>
          <label>Plano<select name=plano>${["teste grátis", "Basic", "Premium", "Prime"].map(pl => `<option value="${pl}" ${(k.teste ? "teste grátis" : (k.plano || "Premium")) === pl ? "selected" : ""}>${pl}</option>`).join("")}</select></label>
          <label>Situação<select name=ativo><option value=1 ${k.ativo ? "selected" : ""}>liberada</option><option value=0 ${k.ativo ? "" : "selected"}>bloqueada</option></select></label>
          <label>Nova senha<input name=senha placeholder="(manter a atual)"></label>
          <button>Salvar alterações</button></form>
        <form method=post action=/admin/pagar><input type=hidden name=id value=${k.id}><input type=hidden name=volta value=${k.id}><button>Pagamento recebido: +30 dias</button></form>
        <h3>Aparelhos (${lap.length}/${MAX_APARELHOS})</h3>${apHtml}
        <p class=info>Criado em ${e((k.criado || "").slice(0, 16).replace("T", " "))}${k.origem === "app" ? " pelo app" : ""}</p>
        <form method=post action=/admin/excluir onsubmit="return confirm('Excluir a conta ${e(k.usuario)}? Os aparelhos dela também saem. Isso não tem como desfazer.')"><input type=hidden name=id value=${k.id}><button class=perigo>Excluir conta</button></form>
      </aside>`;
    }
  }
  return pagina(`<div class='${painel ? "com-painel" : ""}'><main>
    <div class=barra><h1>Painel LumeStarTV</h1>
      <form method=post action=/admin/config class=mini><label>Dias de teste grátis (novo cadastro pelo app)<input type=number name=dias_teste min=0 max=30 value=${e(diasTeste)} style=width:70px></label><button class=sec>Salvar</button></form></div>
    ${msg ? `<div class=msg>${e(msg)}</div>` : ""}
    ${pedidos.length ? `<h2>🔑 Pedidos de nova senha (${pedidos.length})</h2><table><tr><th>Quando</th><th>Conta</th><th>WhatsApp</th><th>Aparelho</th><th></th></tr>${pedidos.map(r => `<tr><td>${e((r.quando || "").replace("T", " ").slice(0, 16))}</td><td><span class=cod>${e(r.usuario)}</span><br>${e(`${r.nome || ""} ${r.sobrenome || ""}`)}</td><td>${e(r.zap)}</td><td>${e(r.ap || "")}</td>
      <td class=acoes><form method=post action=/admin/recuperar-enviar target=_blank><input type=hidden name=id value=${r.id}><button>Enviar pelo WhatsApp</button></form>
      <form method=post action=/admin/recuperar-descartar><input type=hidden name=id value=${r.id}><button class=sec>Descartar</button></form></td></tr>`).join("")}</table>
      <p class=info>Os dados (nome, sobrenome e WhatsApp) já conferiram. Ao clicar em Enviar, a nova senha passa a valer, os aparelhos da conta saem e o WhatsApp abre com o código e a senha prontos — é só tocar em enviar.</p>` : ""}
    <h2>Servidores</h2>
    <p class=info>O servidor <b>ativo</b> vai sozinho para todas as contas no "padrão" e para as contas novas. O endereço nunca aparece no app — nem no entrar, nem no cadastro, nem no convidado.</p>
    <table><tr><th>Ativo</th><th>Nome</th><th>Endereço</th><th>Contas fixas</th><th></th></tr>
      <tr><td><form method=post action=/admin/servidor><input type=hidden name=acao value=ativar><input type=hidden name=id value=""><button class=${ativoId ? "sec" : ""}>${ativoId ? "ativar" : "✓ ativo"}</button></form></td><td>Este painel (nuvem Cloudflare)</td><td>—</td><td>—</td><td></td></tr>
      ${srvs.map(v => `<tr><td><form method=post action=/admin/servidor><input type=hidden name=acao value=ativar><input type=hidden name=id value=${v.id}><button class=${String(v.id) === String(ativoId) ? "" : "sec"}>${String(v.id) === String(ativoId) ? "✓ ativo" : "ativar"}</button></form></td>
        <td>${e(v.nome)}</td><td><code>${e(v.endereco)}</code></td><td>${contas.filter(k => (k.servidor || "").trim() === v.endereco).length}</td>
        <td><form method=post action=/admin/servidor onsubmit="return confirm('Remover o servidor ${e(v.nome)}? As contas fixas nele voltam para o padrão.')"><input type=hidden name=acao value=remover><input type=hidden name=id value=${v.id}><button class=perigo>remover</button></form></td></tr>`).join("")}
    </table>
    <form class=box method=post action=/admin/servidor><input type=hidden name=acao value=novo>
      <label>Nome<input name=nome required placeholder="Ex.: Servidor 2"></label><label>Endereço (https://…)<input name=endereco required></label><button>Cadastrar servidor</button></form>
    <h2>YouTube sem anúncios</h2>
    <form class=box method=post action=/admin/youtube><p style="margin:0">Troca automática do vídeo para o yout-ube.com: <b>${(await config(db, "youtube_reescrita", "1")) !== "0" ? "ligada" : "desligada"}</b></p>
      <button name=on value=${(await config(db, "youtube_reescrita", "1")) !== "0" ? "0" : "1"}>${(await config(db, "youtube_reescrita", "1")) !== "0" ? "Desligar (se o yout-ube cair)" : "Ligar"}</button></form>
    <form class=box method=post action=/admin/anuncio><p style="margin:0">Regra de anúncio (acelerar/pular; entra na Fase 3) — full: <b>${(await config(db, "anuncio_full", "1")) !== "0" ? "ligada" : "desligada"}</b> · lite: <b>${(await config(db, "anuncio_lite", "0")) === "1" ? "ligada" : "desligada"}</b></p>
      <button name=full value=${(await config(db, "anuncio_full", "1")) !== "0" ? "0" : "1"}>${(await config(db, "anuncio_full", "1")) !== "0" ? "Desligar no full" : "Ligar no full"}</button>
      <button name=lite value=${(await config(db, "anuncio_lite", "0")) === "1" ? "0" : "1"} class=sec>${(await config(db, "anuncio_lite", "0")) === "1" ? "Desligar no lite" : "Ligar no lite"}</button></form>
    <p class=info>Desligada, o YouTube do app toca normal (com anúncios). Vale para todos os aparelhos na próxima conferência (até 5 min ou ao abrir o app).</p>
    <h2>Legendas online</h2>
    <form class=box method=post action=/admin/legendas><label>Chave da API do OpenSubtitles${osKey ? " (salva ✓)" : ""}<input name=chave type=password autocomplete=new-password placeholder="${osKey ? "(manter a salva)" : "cole a chave aqui"}"></label><button>Salvar</button>${osKey ? `<button name=apagar value=1 class=perigo>apagar</button>` : ""}</form>
    <p class=info>Com a chave, o app busca legendas na internet pelo painel (a chave nunca vai para o aparelho). Crie em opensubtitles.com › Perfil › API consumers.</p>
    <h2>Atualização do app</h2>
    <form class=box method=post action=/admin/app><label>Versão publicada<input value="${e(appV || "nenhuma ainda")}" disabled></label>
      <label>Enviar a versão nova para<select name=para><option value=todos ${appPara === "todos" ? "selected" : ""}>todos os aparelhos liberados</option><option value=marcados ${appPara === "marcados" ? "selected" : ""}>só os aparelhos marcados</option></select></label><button>Salvar</button></form>
    <p class=info>Cada aparelho é reconhecido pelo código do aparelho + a chave que ele criou na primeira vez (o endereço MAC não serve: o Android entrega o mesmo número falso para todos os apps). O app baixa a atualização daqui, sem depender do GitHub.</p>
    <p class=info>Lite ou full por aparelho: "escolha do usuário" segue o que ele marcou no app (ou o automático: Android 8+ e 64 bits = full). Fixar aqui vale mais que a escolha dele. Full só chega a aparelho capaz.</p>
    <table><tr><th>Aparelho</th><th>Conta</th><th>Versão</th><th>Visto</th><th>Situação</th><th>Lite / full</th><th></th></tr>
      ${inst.map(i => `<tr><td>${e(i.nome || "Aparelho")}<br><small class=cod>${e(i.aparelho.slice(0, 8))}·${e((i.chave || "").slice(0, 6))}</small></td><td>${e(i.conta || "convidado")}</td>
        <td>${e(i.versao || "?")}${appV && maisNova(appV, i.versao) ? " <small class=tag>desatualizado</small>" : ""}${i.baixou ? `<br><small>baixou ${e(i.baixou)}</small>` : ""}</td><td>${e((i.visto || "").replace("T", " ").slice(0, 16))}</td><td>${estInst(i)}</td>
        <td><form method=post action=/admin/nivel-aparelho><input type=hidden name=id value=${i.id}><select name=nivel onchange="this.form.submit()">${[["", "escolha do usuário"], ["lite", "sempre lite"], ["full", "sempre full"]].map(([v, n]) => `<option value="${v}" ${(i.nivel_painel || "") === v ? "selected" : ""}>${n}</option>`).join("")}</select><noscript><button class=sec>ok</button></noscript></form>
          <small>tem: ${e(i.nivel_atual || "?")} · usuário quer: ${e(i.nivel_pedido || "automático")}</small></td>
        <td class=acoes>${[["aceitar", "aceitar chave nova", !!i.chave_nova], ["marcar", "marcar", i.liberado !== 2 && !i.chave_nova], ["normal", "normal", i.liberado !== 1 && !i.chave_nova], ["bloquear", "bloquear", i.liberado !== 0]].filter(x => x[2]).map(([a, n]) =>
          `<form method=post action=/admin/instalacao><input type=hidden name=id value=${i.id}><input type=hidden name=acao value=${a}><button class=${a === "bloquear" ? "perigo" : "sec"}>${n}</button></form>`).join("")}</td></tr>`).join("") || "<tr><td colspan=7>Nenhum aparelho consultou atualização ainda.</td></tr>"}
    </table>
    <h2>Aparelhos: linha de base (Fase 0)</h2>
    ${linhaDeBase(inst)}
    <form class=box method=post action=/admin/nivel><p style="margin:0">Versão completa (full) para Android 8+ de 64 bits: <b>${(await config(db, "nivel_full", "1")) !== "0" ? "ligada" : "desligada (todos recebem a lite)"}</b></p>
      <button name=on value=${(await config(db, "nivel_full", "1")) !== "0" ? "0" : "1"}>${(await config(db, "nivel_full", "1")) !== "0" ? "Desligar (todos recebem a lite)" : "Ligar"}</button></form>
    <p class=info>Lite: Android 5.1+, 32 bits, o app de sempre. Full: Android 8+ e 64 bits, com os recursos novos. Vale na próxima atualização de cada aparelho.</p>
    <h2>Nova conta pelo painel</h2><form class=box method=post action=/admin/nova>
    <label>Código (vazio = automático)<input name=usuario></label><label>Senha (vazio = automática)<input name=senha></label>
    <label>Nome<input name=nome></label><label>Sobrenome<input name=sobrenome></label><label>WhatsApp<input name=whatsapp inputmode=numeric></label>
    <label>Vence<input type=date name=vence value=${somaDias(hoje(), 30)} required></label>
    <button>Criar conta</button></form>
    <h2>Contas (${contas.length}) <button type=button class=sec onclick=todas(true)>👁 mostrar todas as senhas</button> <button type=button class=sec onclick=todas(false)>🙈 ocultar todas</button></h2>
    <table><tr><th>Código / nome</th><th>WhatsApp</th><th>Senha</th><th>Status serv</th><th>Vence</th><th>Aparelhos</th><th></th></tr>${linhas || "<tr><td colspan=7>Nenhuma conta ainda.</td></tr>"}</table>
    <h2>Histórico de cadastro (${hist.length}${hist.length === 300 ? "+" : ""})</h2>
    <form method=post action=/admin/limpar-historico onsubmit="return confirm('Apagar todo o histórico? As contas não são apagadas.')"><button class=sec>Limpar histórico</button></form>
    <table><tr><th>Quando</th><th>O que</th><th>Conta</th><th>Detalhe</th></tr>${hist.map(h => `<tr><td>${e((h.quando || "").replace("T", " "))}</td><td>${e(h.acao)}</td><td>${e(h.usuario)}</td><td>${e(h.detalhe)}</td></tr>`).join("") || "<tr><td colspan=4>Nada registrado ainda.</td></tr>"}</table>
    <p><form method=post action=/admin/sair style=display:inline><button class=sec>Sair do painel</button></form></p>
    </main>${painel}</div>`);
}

// ---------------- POST do painel ----------------
async function postAdmin(db, req, p, ip) {
  const f = Object.fromEntries(await req.formData());
  if (p === "/admin/criar") {
    // primeiro acesso: só cria o administrador com o código de instalação (impede que um estranho chegue antes)
    const n = (await um(db, "select count(*) as n from admin")).n;
    const cod = await config(db, "codigo_instalacao", "");
    if (n > 0 || (f.s || "").length < 8 || !cod || !igual(String(f.codigo || "").trim(), cod)) return ir("/admin?erro=1");
    const [h, sal] = await hashSenha(f.s);
    await roda(db, "insert into admin values(?,?,?)", (f.u || "admin").trim(), h, sal);
    await roda(db, "delete from config where chave='codigo_instalacao'");
    await registrar(db, "Administrador criado", "", "primeiro acesso ao painel na Cloudflare");
    return ir("/admin");
  }
  if (p === "/admin/entrar") {
    if (await bloqueado(db, ip)) return ir("/admin?erro=1");
    const r = await um(db, "select * from admin where usuario=?", (f.u || "").trim());
    if (!r || !await confere(f.s || "", r.hash, r.sal)) { await anotar(db, ip, "falha"); return ir("/admin?erro=1"); }
    const tok = token(); await roda(db, "insert into sessao values(?,?)", tok, Date.now() / 1000);
    return ir("/admin", `painel=${tok}; HttpOnly; Secure; SameSite=Strict; Path=/; Max-Age=43200`);
  }
  if (!await adminOk(db, req)) return ir("/admin");
  let msg = "Salvo.", ver = "", abrir = f.volta || "";
  if (p === "/admin/sair") { await roda(db, "delete from sessao"); return ir("/admin", "painel=; Max-Age=0; Path=/; Secure"); }
  else if (p === "/admin/youtube") {
    const on = f.on === "1" ? "1" : "0";
    await roda(db, "insert or replace into config values('youtube_reescrita',?)", on);
    msg = on === "1" ? "Troca para o yout-ube ligada." : "Troca para o yout-ube desligada: o YouTube do app toca normal.";
    await registrar(db, "Configuração", "", "YouTube sem anúncios " + (on === "1" ? "ligado" : "desligado"));
  }
  else if (p === "/admin/anuncio") {
    for (const n of ["full", "lite"]) if (f[n] === "0" || f[n] === "1") {
      await roda(db, `insert or replace into config values('anuncio_${n}',?)`, f[n]);
      await registrar(db, "Configuração", "", `Regra de anúncio no ${n} ` + (f[n] === "1" ? "ligada" : "desligada"));
      msg = `Regra de anúncio no ${n} ${f[n] === "1" ? "ligada" : "desligada"}.`;
    }
  }
  else if (p === "/admin/nivel") {
    const on = f.on === "1" ? "1" : "0";
    await roda(db, "insert or replace into config values('nivel_full',?)", on);
    msg = on === "1" ? "Versão completa ligada para os aparelhos capazes." : "Versão completa desligada: todos recebem a lite.";
    await registrar(db, "Configuração", "", "Versão completa (full) " + (on === "1" ? "ligada" : "desligada"));
  }
  else if (p === "/admin/legendas") {
    if (f.apagar) { await roda(db, "delete from config where chave='opensubtitles'"); msg = "Chave do OpenSubtitles apagada."; }
    else if ((f.chave || "").trim()) { await roda(db, "insert or replace into config values('opensubtitles',?)", f.chave.trim().slice(0, 200)); msg = "Chave do OpenSubtitles salva. O app já pode buscar legendas online."; }
    await registrar(db, "Configuração", "", "legendas online (OpenSubtitles)");
  }
  else if (p === "/admin/config") {
    const d = Math.max(0, Math.min(30, parseInt(soNumeros(f.dias_teste) || "0")));
    await roda(db, "insert or replace into config values('dias_teste',?)", String(d));
    await registrar(db, "Configuração", "", `dias de teste grátis para novo cadastro: ${d}`); msg = `Novo cadastro pelo app ganha ${d} dia(s) de teste.`;
  } else if (p === "/admin/nova") {
    const u = (f.usuario || "").trim().toLowerCase() || await novoCodigo(db), s = (f.senha || "").trim() || novaSenha();
    if (!data(f.vence)) msg = "Informe a data de vencimento.";
    else if (await um(db, "select 1 as x from conta where usuario=?", u)) msg = "Esse código já existe.";
    else {
      await criarConta(db, u, s, (f.nome || "").trim(), f.vence, (f.sobrenome || "").trim(), soNumeros(f.whatsapp));
      msg = `Conta criada: código ${u}.`; ver = u; abrir = (await um(db, "select id from conta where usuario=?", u)).id;
    }
  } else if (p === "/admin/editar") {
    const antes = await um(db, "select * from conta where id=?", parseInt(f.id)); if (!antes) return ir("/admin");
    abrir = antes.id;
    const novoU = (f.usuario || antes.usuario).trim().toLowerCase();
    if (!data(f.vence)) msg = "Informe a data de vencimento. Nada foi salvo.";
    else if (novoU !== antes.usuario && await um(db, "select 1 as x from conta where usuario=? and id<>?", novoU, antes.id)) msg = `O código ${novoU} já existe. Nada foi salvo.`;
    else {
      const novo = { usuario: novoU, nome: (f.nome || "").trim(), sobrenome: (f.sobrenome || "").trim(), whatsapp: soNumeros(f.whatsapp),
        servidor: (f.servidor || "").trim().replace(/\/+$/, ""), vence: f.vence, pago_em: f.pago_em || null, reativar_dias: parseInt(f.reativar_dias || "0") || 0,
        teste: f.plano === "teste grátis" ? 1 : f.plano ? 0 : parseInt(f.teste || "0"),
        plano: ["Basic", "Premium", "Prime"].includes(f.plano) ? f.plano : (antes.plano || null), ativo: parseInt(f.ativo ?? "1") };
      const nomes = { usuario: "código", nome: "nome", sobrenome: "sobrenome", whatsapp: "WhatsApp", servidor: "servidor", vence: "vencimento", pago_em: "pagamento", reativar_dias: "prazo de reativação", teste: "tipo", plano: "plano", ativo: "situação" };
      const mud = Object.entries(novo).filter(([k, v]) => String(antes[k] ?? "") !== String(v ?? "")).map(([k, v]) => `${nomes[k]} ${antes[k] ?? "—"} → ${v ?? "—"}`);
      await roda(db, "update conta set " + Object.keys(novo).map(k => k + "=?").join(", ") + " where id=?", ...Object.values(novo), antes.id);
      if (f.recursos_form) {
        const pb = f.pode_baixar ? 1 : 0, p4 = f.pode_4k ? 1 : 0;
        if (pb !== (antes.pode_baixar === 0 ? 0 : 1) || p4 !== (antes.pode_4k === 0 ? 0 : 1)) {
          await roda(db, "update conta set pode_baixar=?, pode_4k=? where id=?", pb, p4, antes.id);
          mud.push(`baixar: ${pb ? "sim" : "não"} · 4K: ${p4 ? "sim" : "não"}`);
        }
      }
      const mAntes = await mestres(db, antes);
      const mNovos = [0, 1, 2].map(i => ({ nome: String(f[`iptv_nome_${i}`] || "").trim().slice(0, 40), url: String(f[`iptv_url_${i}`] || "").trim().replace(/\/+$/, "").slice(0, 300),
        usuario: String(f[`iptv_usuario_${i}`] || "").trim().slice(0, 120), senha: String(f[`iptv_senha_${i}`] || "").slice(0, 120),
        reservas: String(f[`iptv_reservas_${i}`] || "").split(/\r?\n/).map(x => x.trim().replace(/\/+$/, "")).filter(Boolean).slice(0, 5).map(x => x.slice(0, 300)) }));
      if ("iptv_url_0" in f && JSON.stringify(mAntes) !== JSON.stringify(mNovos)) {
        const ruim = mNovos.map(m => [m.url, ...m.reservas]).flat().find(u => u && !/^https?:\/\/[^\s]+$/i.test(u));
        if (ruim) msg = `URL do Mestre IPTV inválida (comece com http:// ou https://): ${ruim}. Os Mestres não foram salvos.`;
        else {
          await roda(db, "update conta set iptv=? where id=?", mNovos.some(m => m.url || m.usuario) ? await cifra(db, JSON.stringify(mNovos)) : null, antes.id);
          mud.push("Mestres IPTV " + mNovos.map((m, i) => JSON.stringify(m) !== JSON.stringify(mAntes[i]) ? (i + 1) : null).filter(Boolean).join(", ") + " alterados");
        }
      }
      if (f.senha) {
        const [h, sal] = await hashSenha(f.senha);
        await roda(db, "update conta set hash=?, sal=?, senha_cifrada=? where id=?", h, sal, await cifra(db, f.senha), antes.id);
        await roda(db, "delete from aparelho where conta_id=?", antes.id); msg = "Salvo. Senha trocada: os aparelhos precisam entrar de novo.";
        mud.push("senha trocada"); ver = novoU;
      }
      if (mud.length) await registrar(db, "Conta alterada", novoU, mud.join("; "));
    }
  } else if (p === "/admin/pagar") {
    const k = await um(db, "select * from conta where id=?", parseInt(f.id)); if (!k) return ir("/admin");
    abrir = abrir || (f.volta ? k.id : "");
    const base = [data(k.vence) || hoje(), hoje()].sort().pop(); const v = somaDias(base, 30);
    await roda(db, "update conta set vence=?, pago_em=?, ativo=1, teste=0 where id=?", v, hoje(), k.id);
    msg = `Pagamento registrado: ${k.usuario} vence em ${br(v)}.`;
    await registrar(db, "Pagamento recebido", k.usuario, `+30 dias · vence ${v}`);
  } else if (p === "/admin/recuperar-enviar") {
    const r = await um(db, "select * from recuperacao where id=? and enviado is null", parseInt(f.id));
    const k = r && await um(db, "select * from conta where id=?", r.conta_id);
    const nova = r && await decifra(db, r.senha_cifrada);
    if (!k || !nova) return ir("/admin?msg=" + encodeURIComponent("Pedido não encontrado (já enviado?)."));
    const [h, sal] = await hashSenha(nova);
    await roda(db, "update conta set hash=?, sal=?, senha_cifrada=? where id=?", h, sal, r.senha_cifrada, k.id);
    await roda(db, "delete from aparelho where conta_id=?", k.id);
    await roda(db, "update recuperacao set enviado=? where id=?", agora(), r.id);
    await registrar(db, "Nova senha enviada pelo WhatsApp", k.usuario, "senha trocada; aparelhos precisam entrar de novo");
    const texto = `Olá, ${k.nome || ""}! Aqui é o suporte do LumeStarTV.\nSeu código de usuário: ${k.usuario}\nSua nova senha: ${nova}\nNo app, toque em Entrar e use esses dados.`;
    return ir("https://wa.me/55" + soNumeros(k.whatsapp).replace(/^55(?=\d{10,11}$)/, "") + "?text=" + encodeURIComponent(texto));
  } else if (p === "/admin/recuperar-descartar") {
    await roda(db, "delete from recuperacao where id=? and enviado is null", parseInt(f.id)); msg = "Pedido descartado.";
  } else if (p === "/admin/servidor") {
    if (f.acao === "novo") {
      const nome = String(f.nome || "").trim().slice(0, 40), end = String(f.endereco || "").trim().replace(/\/+$/, "");
      if (!nome || !/^https?:\/\/[^\s]+$/.test(end)) msg = "Informe um nome e um endereço começando com https://";
      else { await roda(db, "insert into servidor(nome,endereco,criado) values(?,?,?)", nome, end, agora()); await registrar(db, "Servidor cadastrado", "", nome); msg = `Servidor ${nome} cadastrado.`; }
    } else if (f.acao === "ativar") {
      await roda(db, "insert or replace into config values('servidor_ativo',?)", String(f.id || ""));
      const n = f.id ? (await um(db, "select nome from servidor where id=?", parseInt(f.id)) || {}).nome : "este painel";
      await registrar(db, "Servidor ativo trocado", "", n || ""); msg = `Servidor ativo: ${n}. As contas no padrão passam a usar este servidor na próxima conferência do app.`;
    } else if (f.acao === "remover") {
      const v = await um(db, "select * from servidor where id=?", parseInt(f.id));
      if (v) {
        await roda(db, "update conta set servidor=null where trim(servidor)=?", v.endereco);
        await roda(db, "delete from servidor where id=?", v.id);
        if (String(await config(db, "servidor_ativo", "")) === String(v.id)) await roda(db, "insert or replace into config values('servidor_ativo','')");
        await registrar(db, "Servidor removido", "", v.nome); msg = `Servidor ${v.nome} removido.`;
      }
    }
  } else if (p === "/admin/app") {
    const para = f.para === "marcados" ? "marcados" : "todos";
    await roda(db, "insert or replace into config values('app_para',?)", para);
    await registrar(db, "Atualização do app", "", para === "todos" ? "versão nova para todos os aparelhos liberados" : "versão nova só para os aparelhos marcados");
    msg = para === "todos" ? "A versão nova vai para todos os aparelhos liberados." : "A versão nova vai só para os aparelhos marcados.";
  } else if (p === "/admin/instalacao") {
    const i = await um(db, "select * from instalacao where id=?", parseInt(f.id));
    if (i) {
      if (f.acao === "aceitar") await roda(db, "update instalacao set chave=chave_nova, chave_nova=null where id=?", i.id);
      else if (f.acao === "marcar") await roda(db, "update instalacao set liberado=2 where id=?", i.id);
      else if (f.acao === "normal") await roda(db, "update instalacao set liberado=1 where id=?", i.id);
      else if (f.acao === "bloquear") await roda(db, "update instalacao set liberado=0 where id=?", i.id);
      await registrar(db, "Aparelho do app: " + f.acao, i.conta || "", i.nome || ""); msg = "Aparelho atualizado.";
    }
  } else if (p === "/admin/nivel-aparelho") {
    const i = await um(db, "select * from instalacao where id=?", parseInt(f.id));
    const nv = f.nivel === "lite" || f.nivel === "full" ? f.nivel : "";
    if (i) {
      await roda(db, "update instalacao set nivel_painel=? where id=?", nv, i.id);
      await registrar(db, "Lite/full do aparelho", i.conta || "", `${i.nome || "Aparelho"}: ${nv || "escolha do usuário"}`);
      msg = nv ? `Este aparelho vai receber a versão ${nv} na próxima conferência de atualização.` : "Este aparelho volta a seguir a escolha do usuário.";
    }
  } else if (p === "/admin/aparelho") {
    const a = await um(db, "select aparelho.nome as nome, conta.usuario as usuario from aparelho join conta on conta.id=aparelho.conta_id where aparelho.id=?", parseInt(f.id));
    await roda(db, "delete from aparelho where id=?", parseInt(f.id)); msg = "Aparelho removido.";
    if (a) await registrar(db, "Aparelho removido pelo painel", a.usuario, a.nome || "");
  } else if (p === "/admin/limpar-historico") {
    await roda(db, "delete from historico"); msg = "Histórico apagado. As contas continuam como estavam.";
  } else if (p === "/admin/excluir") {
    const k = await um(db, "select usuario from conta where id=?", parseInt(f.id));
    if (k) { await roda(db, "delete from aparelho where conta_id=?", parseInt(f.id)); await roda(db, "delete from conta where id=?", parseInt(f.id));
      await registrar(db, "Conta excluída", k.usuario, "removida pelo painel"); msg = `Conta ${k.usuario} excluída.`; abrir = ""; }
  }
  return ir("/admin?msg=" + encodeURIComponent(msg) + (ver ? "&ver=" + encodeURIComponent(ver) : "") + (abrir ? `&abrir=${abrir}` : ""));
}

// ---------------- atualização do app por aparelho ----------------
// Cada aparelho manda o seu código (derivado do ANDROID_ID, o mesmo das contas) e uma chave que ele mesmo sorteou na
// primeira vez. A chave fica guardada aqui só como resumo (SHA-256). Se outro aparelho tentar usar o mesmo código com
// outra chave (ou o app foi reinstalado), ele fica "aguardando" até o administrador aceitar no painel.
// liberado: 0 bloqueado · 1 recebe quando a versão vai para todos · 2 marcado (recebe também quando vai só para os marcados)
const sha = async t => hex(await crypto.subtle.digest("SHA-256", enc.encode(t)));
function maisNova(a, b) {
  const pa = String(a || "").replace(/^v/, "").split(".").map(x => parseInt(x) || 0), pb = String(b || "").replace(/^v/, "").split(".").map(x => parseInt(x) || 0);
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) { const x = pa[i] || 0, y = pb[i] || 0; if (x !== y) return x > y; }
  return false;
}
async function bilhete(db, aparelho, versao, exp) { return hex((await hmac(await chaveCifra(db), enc.encode(`apk|${aparelho}|${versao}|${exp}`))).slice(0, 16)); }
// Fase 0: capacidades do aparelho (só números e nomes técnicos; nada pessoal). aberturas/quedas/anrs chegam como
// "desde o último envio" e somam aqui, para o painel calcular a taxa sem fechamento (crash-free) e de travamento (ANR).
const inteiro = (x, max) => { const n = Math.floor(Number(x)); return Number.isFinite(n) && n >= 0 ? Math.min(n, max) : 0; };
async function guardarCap(db, id, c) {
  if (!c || typeof c !== "object") return;
  const cap = {
    api: inteiro(c.api, 99), abis: (Array.isArray(c.abis) ? c.abis : []).map(x => String(x).replace(/[^a-z0-9_-]/gi, "").slice(0, 16)).slice(0, 4),
    ram: inteiro(c.ram, 65536), webview: inteiro(c.webview, 999), pip: !!c.pip, tv: !!c.tv,
    abertura: inteiro(c.abertura, 120000), nivel: c.nivel === "full" ? "full" : c.nivel === "lite" ? "lite" : "",
  };
  await roda(db, "update instalacao set cap=?, aberturas=coalesce(aberturas,0)+?, quedas=coalesce(quedas,0)+?, anrs=coalesce(anrs,0)+? where id=?",
    JSON.stringify(cap), inteiro(c.aberturas, 1000), inteiro(c.quedas, 1000), inteiro(c.anrs, 1000), id);
}
/** Resumo da base instalada para decidir lite/full e acompanhar os orçamentos (Fase 0). */
function linhaDeBase(inst) {
  const l = inst.map(i => { try { return { i, c: JSON.parse(i.cap || "null") }; } catch { return { i, c: null }; } }).filter(x => x.c);
  if (!l.length) return "<p class=info>Ainda sem dados: os aparelhos mandam as capacidades a partir da próxima versão do app, ao conferir atualização.</p>";
  const conta = f => { const m = {}; for (const x of l) { const k = f(x.c); m[k] = (m[k] || 0) + 1; } return Object.entries(m).sort((a, b) => b[1] - a[1]).map(([k, n]) => `${e(k)}: <b>${n}</b>`).join(" · "); };
  const pct = (a, b) => b ? (100 * a / b).toFixed(1) + "%" : "—";
  const ab = l.map(x => x.c.abertura).filter(n => n > 0).sort((a, b) => a - b), q = p => ab.length ? ab[Math.min(ab.length - 1, Math.floor(p * ab.length))] + " ms" : "—";
  const tot = l.reduce((s, x) => s + (x.i.aberturas || 0), 0), qd = l.reduce((s, x) => s + (x.i.quedas || 0), 0), an = l.reduce((s, x) => s + (x.i.anrs || 0), 0);
  const full = c => c.api >= 26 && c.abis.includes("arm64-v8a");
  return `<table><tr><th>Medida</th><th>Base instalada (${l.length} aparelho(s) com dados)</th></tr>
    <tr><td>Nível que receberiam</td><td>${conta(c => full(c) ? "full (Android 8+ e 64 bits)" : "lite")}</td></tr>
    <tr><td>Android (API)</td><td>${conta(c => "API " + c.api)}</td></tr>
    <tr><td>Arquitetura</td><td>${conta(c => c.abis.includes("arm64-v8a") ? "64 bits (arm64)" : (c.abis[0] || "?") + " (só 32 bits)")}</td></tr>
    <tr><td>Memória</td><td>${conta(c => c.ram < 1536 ? "até 1,5 GB" : c.ram < 3072 ? "1,5 a 3 GB" : "3 GB ou mais")}</td></tr>
    <tr><td>WebView</td><td>${conta(c => !c.webview ? "desconhecido" : c.webview < 80 ? "abaixo de 80 (sem embed)" : "80 ou mais")}</td></tr>
    <tr><td>Picture-in-Picture</td><td>${conta(c => c.pip ? "tem" : "não tem")}</td></tr>
    <tr><td>Abertura a frio</td><td>mediana <b>${q(.5)}</b> · 90% em até <b>${q(.9)}</b> (meta: lite < 1500 ms, full < 1200 ms)</td></tr>
    <tr><td>Sem fechar sozinho</td><td><b>${pct(tot - qd, tot)}</b> das ${tot} aberturas (meta ≥ 99,5%)</td></tr>
    <tr><td>Travamentos (ANR)</td><td><b>${pct(an, tot)}</b> (meta < 0,3%; só Android 11+ informa)</td></tr></table>`;
}

async function versao(db, d, ip, env, req) {
  const ap = String(d.aparelho || "").toLowerCase(), chave = String(d.chave || "");
  if (!/^[0-9a-f]{16,64}$/.test(ap) || chave.length < 32) return json(400, { ok: false, erro: "Aparelho sem identificação." });
  if ((await contar(db, ip, "versao", 3600)) >= 60) return json(429, { ok: false, erro: "Muitas consultas. Tente mais tarde." });
  await anotar(db, ip, "versao");
  const h = await sha("lumestar-chave:" + chave), nome = String(d.nome || "").slice(0, 60), sua = String(d.versao || "").slice(0, 20);
  const conta = d.token ? await um(db, "select conta.usuario as u from aparelho join conta on conta.id=aparelho.conta_id where aparelho.token=?", String(d.token)) : null;
  let r = await um(db, "select * from instalacao where aparelho=?", ap);
  if (!r) {
    await roda(db, "insert into instalacao(aparelho,chave,nome,versao,conta,primeiro,visto,liberado,ip) values(?,?,?,?,?,?,?,1,?)", ap, h, nome, sua, conta ? conta.u : null, agora(), agora(), ip);
    await registrar(db, "Novo aparelho com o app", conta ? conta.u : "", `${nome} · versão ${sua}`);
    r = await um(db, "select * from instalacao where aparelho=?", ap);
  } else if (!igual(r.chave || "", h)) {
    // código conhecido com chave diferente: guarda o pedido e espera o administrador aceitar
    await guardarCap(db, r.id, d.cap);
    if (!igual(r.chave_nova || "", h)) { await roda(db, "update instalacao set chave_nova=?, visto=? where id=?", h, agora(), r.id); await registrar(db, "Aparelho com chave nova (aguardando aceitar)", conta ? conta.u : "", `${nome} · versão ${sua}`); }
    return json(200, { ok: true, versao: await config(db, "app_versao", ""), nova: false, liberado: false, aviso: "Aparelho aguardando liberação no painel." });
  } else {
    await roda(db, "update instalacao set nome=?, versao=?, visto=?, ip=?, conta=coalesce(?,conta) where id=?", nome || r.nome, sua, agora(), ip, conta ? conta.u : null, r.id);
  }
  await guardarCap(db, r.id, d.cap);
  const v = await config(db, "app_versao", ""), para = await config(db, "app_para", "todos");
  // Fase 1: o nível sai das capacidades (Android 8+ e 64 bits = full), com interruptor geral no painel.
  // Sem capacidades (versões até 0.13.2) = lite, que instala em todo aparelho a partir do Android 5.1.
  const cap = d.cap && typeof d.cap === "object" ? d.cap : null;
  const api = cap ? inteiro(cap.api, 99) : 0;
  // Lite ou full: 1) o que o administrador fixou para este aparelho; 2) desligado no geral = lite; 3) o que o usuário escolheu no app;
  // 4) automático (Android 8+ e 64 bits = full). Full só vai para aparelho capaz (senão não instala).
  const valido = x => x === "lite" || x === "full" ? x : "";
  const pedido = valido(String(d.nivel_pedido || "")), atual = valido(String(d.nivel_atual || "")) || (/-full$/.test(sua) ? "full" : /-lite$/.test(sua) ? "lite" : "");
  // capaz de rodar a full: o app novo diz; o antigo só manda as capacidades uma vez (então vale a guardada); quem já roda a full é capaz
  let capGuardada = null; try { capGuardada = r.cap ? JSON.parse(r.cap) : null; } catch { }
  const ehCapaz = c => !!(c && inteiro(c.api, 99) >= 26 && Array.isArray(c.abis) && c.abis.includes("arm64-v8a"));
  const capaz = typeof d.capaz_full === "boolean" ? d.capaz_full : (ehCapaz(cap) || ehCapaz(capGuardada) || atual === "full");
  const painelNv = valido(r.nivel_painel || ""), geralFull = (await config(db, "nivel_full", "1")) !== "0";
  let nivel, origem;
  if (painelNv) { nivel = painelNv; origem = "painel"; }
  else if (!geralFull) { nivel = "lite"; origem = "painel"; }
  else if (pedido) { nivel = pedido; origem = "usuario"; }
  else { nivel = capaz ? "full" : "lite"; origem = "auto"; }
  if (nivel === "full" && !capaz) { nivel = "lite"; origem += "-incapaz"; }
  if (pedido !== (r.nivel_pedido || "") || atual !== (r.nivel_atual || "")) await roda(db, "update instalacao set nivel_pedido=?, nivel_atual=? where id=?", pedido, atual, r.id);
  const semSuporte = api > 0 && api < 22; // Android 5.0: o app novo não instala mais
  // troca na mesma versão só quando alguém pediu (o usuário no app ou o administrador para este aparelho);
  // o automático e o interruptor geral mudam o nível só na próxima versão, sem aviso extra
  const explicito = origem === "usuario" || !!painelNv;
  const troca = explicito && !!atual && atual !== nivel && !!v && !maisNova(sua, v);
  const nova = !!v && (maisNova(v, sua) || troca) && !semSuporte;
  const liberado = r.liberado === 2 || (r.liberado === 1 && para === "todos") || (troca && r.liberado !== 0);
  const resp = { ok: true, versao: v, nova, liberado, nivel, origem, troca, capaz };
  if (semSuporte) resp.aviso = "Este aparelho (Android 5.0) não recebe mais atualizações. A versão instalada continua funcionando.";
  if (nova && liberado) {
    const exp = Math.floor(Date.now() / 1000) + 30 * 60;
    resp.link = `/app/apk?a=${ap}&v=${encodeURIComponent(v)}&n=${nivel}&x=${exp}&t=${await bilhete(db, ap, v, exp)}`;
    const m = env && env.APK ? await env.APK.get(`apk:${v}:${nivel}`, { type: "json" }) : null;
    resp.tamanho = (m && m.tamanho) || parseInt(await config(db, "app_tamanho", "0")) || 0;
  }
  return json(200, resp);
}
async function baixarApk(db, url, env, ctx) {
  const q = Object.fromEntries(url.searchParams), exp = parseInt(q.x || "0");
  if (!q.a || !q.v || !exp || exp < Date.now() / 1000 || !igual(String(q.t || ""), await bilhete(db, q.a, q.v, exp))) return json(403, { ok: false, erro: "Link de atualização vencido. Abra Atualização do app de novo." });
  const r = await um(db, "select liberado from instalacao where aparelho=?", q.a);
  if (!r || r.liberado === 0) return json(403, { ok: false, erro: "Este aparelho não está liberado para atualizar." });
  // arquivo do nível pedido (apk:VER:lite / apk:VER:full); versões publicadas antes da Fase 1 têm um arquivo só (apk:VER)
  const nivel = q.n === "full" || q.n === "lite" ? q.n : "";
  let pre = nivel ? `apk:${q.v}:${nivel}` : `apk:${q.v}`;
  let meta = env.APK ? await env.APK.get(pre, { type: "json" }) : null;
  if (!meta && nivel && env.APK) { pre = `apk:${q.v}`; meta = await env.APK.get(pre, { type: "json" }); }
  if (meta && meta.partes) {
    // junta as partes guardadas no KV num fluxo só, sem carregar o arquivo inteiro na memória
    const { readable, writable } = new TransformStream();
    ctx.waitUntil((async () => {
      for (let i = 0; i < meta.partes; i++) {
        const parte = await env.APK.get(`${pre}:${i}`, { type: "stream" });
        if (!parte) { await writable.abort("parte faltando"); return; }
        await parte.pipeTo(writable, { preventClose: i < meta.partes - 1 });
      }
    })());
    await roda(db, "update instalacao set baixou=? where aparelho=?", `${q.v} · ${agora()}`, q.a);
    return new Response(readable, { headers: { "Content-Type": "application/vnd.android.package-archive", "Content-Length": String(meta.tamanho), "Content-Disposition": "attachment; filename=LumeStarTV.apk", ...SEG } });
  }
  return json(404, { ok: false, erro: "Versão ainda não disponível. Tente em alguns minutos." });
}

// ---------------- API do app ----------------
async function api(db, req, p, ip, env) {
  let d; try { d = JSON.parse(await req.text() || "{}"); } catch { return json(400, { ok: false, erro: "Pedido inválido." }); }
  if (p === "/api/versao") return await versao(db, d, ip, env, req);
  youtubeLigado = (await config(db, "youtube_reescrita", "1")) !== "0";
  anuncioFull = (await config(db, "anuncio_full", "1")) !== "0"; anuncioLite = (await config(db, "anuncio_lite", "0")) === "1";
  const ativo = await servidorAtivo(db);
  if (p === "/api/entrar") {
    if (await bloqueado(db, ip)) return json(429, { ok: false, erro: "Muitas tentativas. Espere 15 minutos." });
    const u = String(d.usuario || "").trim().toLowerCase();
    const k = await um(db, "select * from conta where usuario=?", u);
    if (!k || !await confere(String(d.senha || ""), k.hash, k.sal)) {
      await anotar(db, ip, "falha");
      await registrar(db, "Senha errada no app", u.slice(0, 40), `${String(d.nome || "").slice(0, 60)} · ${ip}`);
      return json(401, { ok: false, erro: "Usuário ou senha errados." });
    }
    const ap = String(d.aparelho || "").slice(0, 64) || hex(aleatorio(8));
    const ja = await um(db, "select id from aparelho where conta_id=? and aparelho=?", k.id, ap);
    const n = (await um(db, "select count(*) as n from aparelho where conta_id=?", k.id)).n;
    if (!ja && n >= MAX_APARELHOS) {
      await registrar(db, "Aparelho recusado (limite)", k.usuario, String(d.nome || "").slice(0, 60));
      return json(403, { ok: false, erro: `Esta conta já está em ${MAX_APARELHOS} aparelhos. Saia da conta em um deles ou peça para liberar.` });
    }
    const tok = token();
    if (ja) await roda(db, "update aparelho set token=?, nome=?, visto=? where id=?", tok, String(d.nome || "").slice(0, 60), agora(), ja.id);
    else await roda(db, "insert into aparelho(conta_id,aparelho,nome,token,visto) values(?,?,?,?,?)", k.id, ap, String(d.nome || "").slice(0, 60), tok, agora());
    await registrar(db, "Entrou no app", k.usuario, `${String(d.nome || "").slice(0, 60)}${ja ? "" : " (novo aparelho)"} · ${estado(k)}`);
    return json(200, await comMestres(db, k, resumo(k, tok, ativo)));
  }
  if (p === "/api/cadastrar") {
    if ((await contar(db, ip, "cadastro", 86400)) >= 5) return json(429, { ok: false, erro: "Muitos cadastros por esta rede hoje. Tente amanhã ou fale com o suporte." });
    const nome = String(d.nome_pessoa || "").trim().slice(0, 40), sobrenome = String(d.sobrenome || "").trim().slice(0, 60);
    const zap = soNumeros(d.whatsapp).slice(0, 13), ap = String(d.aparelho || "").slice(0, 64);
    if (nome.length < 2 || sobrenome.length < 2) return json(400, { ok: false, erro: "Preencha nome e sobrenome." });
    if (zap.length < 10) return json(400, { ok: false, erro: "WhatsApp com DDD, só números (ex.: 22999998888)." });
    if (ap && await um(db, "select 1 as x from conta where aparelho_cad=?", ap)) return json(409, { ok: false, erro: "Este aparelho já fez um cadastro. Entre com o seu código e senha; se perdeu, fale com o suporte." });
    const cod = await novoCodigo(db), senha = novaSenha(), dias = parseInt(await config(db, "dias_teste", "1") || "0") || 0;
    await criarConta(db, cod, senha, nome, somaDias(hoje(), dias), sobrenome, zap, 1, "app", ap || null, false);
    const k = await um(db, "select * from conta where usuario=?", cod);
    const tok = token();
    await roda(db, "insert into aparelho(conta_id,aparelho,nome,token,visto) values(?,?,?,?,?)", k.id, ap || hex(aleatorio(8)), String(d.nome || "").slice(0, 60), tok, agora());
    await anotar(db, ip, "cadastro");
    const r = resumo(k, tok, ativo); r.senha = senha;
    return json(200, r);
  }
  if (p === "/api/recuperar") {
    // Recuperar a senha: nome, sobrenome e WhatsApp têm de bater com o cadastro. A nova senha fica preparada e só passa
    // a valer quando o administrador a envia pelo WhatsApp da própria conta (ninguém troca a senha de outra pessoa).
    if ((await contar(db, ip, "recuperar", 86400)) >= 5) return json(429, { ok: false, erro: "Muitos pedidos por esta rede hoje. Tente amanhã ou fale com o suporte." });
    await anotar(db, ip, "recuperar");
    const limpa = s => String(s || "").normalize("NFD").replace(/[\u0300-\u036f]/g, "").trim().toLowerCase().replace(/\s+/g, " ");
    const nome = limpa(d.nome_pessoa), sob = limpa(d.sobrenome), zap = soNumeros(d.whatsapp).replace(/^55(?=\d{10,11}$)/, "");
    if (nome.length < 2 || sob.length < 2 || zap.length < 10) return json(400, { ok: false, erro: "Preencha nome, sobrenome e WhatsApp com DDD." });
    const k = (await todos(db, "select * from conta where whatsapp like ?", "%" + zap.slice(-8)))
      .find(c => soNumeros(c.whatsapp).replace(/^55(?=\d{10,11}$)/, "") === zap && limpa(c.nome) === nome && limpa(c.sobrenome) === sob);
    if (!k) { await registrar(db, "Recuperação recusada (dados não conferem)", "", `${d.nome_pessoa || ""} ${d.sobrenome || ""} · ${ip}`); return json(404, { ok: false, erro: "Não encontramos um cadastro com esses dados. Confira nome, sobrenome e WhatsApp (com DDD), iguais aos do cadastro." }); }
    const nova = novaSenha();
    await roda(db, "delete from recuperacao where conta_id=? and enviado is null", k.id);
    await roda(db, "insert into recuperacao(conta_id,senha_cifrada,quando,aparelho) values(?,?,?,?)", k.id, await cifra(db, nova), agora(), String(d.nome || "").slice(0, 60));
    await registrar(db, "Pedido de nova senha", k.usuario, `${String(d.nome || "").slice(0, 60)} · aguardando envio pelo WhatsApp`);
    return json(200, { ok: true, msg: `Dados conferidos! Você vai receber o seu código e uma nova senha no WhatsApp terminado em ${zap.slice(-2)}.` });
  }
  const a = await um(db, "select * from aparelho where token=?", String(d.token || ""));
  if (!a) return json(401, { ok: false, erro: "Sessão encerrada. Entre de novo." });
  if (p === "/api/sair") {
    const k = await um(db, "select usuario from conta where id=?", a.conta_id);
    await roda(db, "delete from aparelho where id=?", a.id); await registrar(db, "Saiu da conta no app", k ? k.usuario : "", a.nome || "");
    return json(200, { ok: true });
  }
  if (p === "/api/sync") {
    // junta o diário do aparelho com o da conta: em cada chave vale a mudança mais nova; devolve o diário completo
    const k = await um(db, "select id from conta where id=?", a.conta_id);
    if (!k) return json(401, { ok: false, erro: "Conta não encontrada." });
    const linha = await um(db, "select diario from sincronia where conta_id=?", a.conta_id);
    let base = {}; try { base = JSON.parse(linha ? linha.diario : "{}") || {}; } catch (e) { base = {}; }
    const vem = d.diario && typeof d.diario === "object" ? d.diario : {};
    let n = 0;
    for (const [ch, v] of Object.entries(vem)) {
      if (n++ > 3000 || !/^[fsp]:.{1,300}$/.test(ch) || !Array.isArray(v) || typeof v[0] !== "number") continue;
      if (!base[ch] || base[ch][0] < v[0]) base[ch] = v.slice(0, 3).map(x => Number(x) || 0);
    }
    const chaves = Object.keys(base);
    if (chaves.length > 4000) chaves.sort((x, y) => base[x][0] - base[y][0]).slice(0, chaves.length - 4000).forEach(c => delete base[c]);
    await roda(db, "insert or replace into sincronia(conta_id,diario,atualizado,aparelho) values(?,?,?,?)", a.conta_id, JSON.stringify(base), agora(), (a.nome || "").slice(0, 60));
    await roda(db, "update aparelho set visto=? where id=?", agora(), a.id);
    return json(200, { ok: true, diario: base });
  }
  if (p === "/api/legendas") {
    // legenda online: a chave do OpenSubtitles fica só no painel; o app pede por aqui
    const chave = await config(db, "opensubtitles", "");
    if (!chave) return json(200, { ok: false, erro: "Legendas online ainda não configuradas no painel." });
    const hd = { "Api-Key": chave, "User-Agent": "LumeStarTV v1", "Accept": "application/json", "Content-Type": "application/json" };
    if (d.baixar) {
      const r = await fetch("https://api.opensubtitles.com/api/v1/download", { method: "POST", headers: hd, body: JSON.stringify({ file_id: parseInt(d.baixar), sub_format: "srt" }) });
      const j = await r.json().catch(() => ({}));
      return j.link ? json(200, { ok: true, link: j.link }) : json(200, { ok: false, erro: j.message || "Não deu para baixar essa legenda agora." });
    }
    const q = String(d.titulo || "").slice(0, 120), ano = parseInt(d.ano) || 0, lang = /^[a-z]{2}(-[a-z]{2})?$/i.test(d.idioma || "") ? d.idioma : "pt-br";
    if (!q) return json(400, { ok: false, erro: "Sem título." });
    const u = "https://api.opensubtitles.com/api/v1/subtitles?" + new URLSearchParams({ query: q, languages: lang, ...(ano ? { year: String(ano) } : {}), ...(d.temporada ? { season_number: String(d.temporada), episode_number: String(d.episodio || 1) } : {}) });
    const r = await fetch(u, { headers: hd }); const j = await r.json().catch(() => ({}));
    const l = (j.data || []).slice(0, 12).map(x => ({ id: x.attributes?.files?.[0]?.file_id, nome: x.attributes?.release || x.attributes?.feature_details?.title || q, idioma: x.attributes?.language, baixadas: x.attributes?.download_count || 0 })).filter(x => x.id);
    return json(200, { ok: true, lista: l });
  }
  if (p === "/api/estado") {
    await roda(db, "update aparelho set visto=? where id=?", agora(), a.id);
    const kc = await um(db, "select * from conta where id=?", a.conta_id);
    return json(200, await comMestres(db, kc, resumo(kc, null, ativo)));
  }
  return json(404, { ok: false });
}

/** Vídeos e base da assistente IA (0.16.5), guardados no KV "APK" com a chave ia:<arquivo> pelo painel.yml. */
async function midiaIa(env, nome) {
  if (!/^[a-z0-9_]{1,60}\.(mp4|json)$/.test(nome) || !env.APK) return json(404, { ok: false });
  const v = await env.APK.get("ia:" + nome, { type: "stream" });
  if (!v) return json(404, { ok: false });
  const tipo = nome.endsWith(".json") ? "application/json; charset=utf-8" : "video/mp4";
  return new Response(v, { headers: { "content-type": tipo, "cache-control": nome.endsWith(".json") ? "no-cache" : "public, max-age=86400" } });
}

export default {
  async fetch(req, env, ctx) {
    const db = env.DB, url = new URL(req.url), p = url.pathname, ip = req.headers.get("CF-Connecting-IP") || "?";
    try {
      if (req.method === "POST") {
        if (p.startsWith("/api/")) return await api(db, req, p, ip, env);
        if (p.startsWith("/admin/")) return await postAdmin(db, req, p, ip);
        return json(404, { ok: false });
      }
      if (p === "/saude") return json(200, { ok: true });
      if (p === "/app/apk") return await baixarApk(db, url, env, ctx);
      if (p.startsWith("/midia/ia/")) return await midiaIa(env, p.slice(10));
      if (p === "/" || p === "/admin") {
        const q = Object.fromEntries(url.searchParams);
        const temAdmin = (await um(db, "select count(*) as n from admin")).n > 0;
        if (!temAdmin) return html(200, pagina(`<h1>Painel LumeStarTV</h1><p>Primeiro acesso: crie o administrador.</p>${q.erro ? "<div class=msg>Código de instalação errado (ou senha com menos de 8 caracteres).</div>" : ""}
          <form class=box method=post action=/admin/criar><label>Código de instalação<input name=codigo required autocomplete=off></label><label>Usuário<input name=u required></label>
          <label>Senha (mín. 8)<input name=s type=password minlength=8 required></label><button>Criar</button></form>`));
        if (!await adminOk(db, req)) return html(200, pagina(`<h1>Painel LumeStarTV</h1>${q.erro ? "<div class=msg>Usuário ou senha errados.</div>" : ""}
          <form class=box method=post action=/admin/entrar><label>Usuário<input name=u required></label>
          <label>Senha<input name=s type=password required></label><button>Entrar</button></form>`));
        return html(200, await lista(db, q.msg || "", q.ver, q.abrir));
      }
      return html(404, pagina("<h1>Não encontrado</h1>"));
    } catch (err) {
      return json(500, { ok: false, erro: "Erro no servidor. Tente de novo em instantes." });
    }
  },
  // limpeza diária: tentativas antigas e sessões vencidas
  async scheduled(ev, env) {
    const s = Math.floor(Date.now() / 1000);
    await env.DB.prepare("delete from tentativa where quando<?").bind(s - 86400 * 2).run();
    await env.DB.prepare("delete from sessao where criado<?").bind(s - 12 * 3600).run();
  },
};
