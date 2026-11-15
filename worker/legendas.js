/**
 * Legendas do LumeStarTV pela internet (fontes da lista public-apis: OpenSubtitles; e SubDL).
 * As chaves ficam só aqui, como segredos do Cloudflare; o app nunca vê nenhuma.
 * O que é baixado fica no cache do Cloudflare por 30 dias: a mesma legenda não gasta a cota de novo.
 *
 *   GET /legendas?tmdb=123&tv=0|1&s=1&e=2   → lista de opções em português do Brasil
 *   GET /legenda?fonte=os|subdl&id=...      → o arquivo da legenda (SRT em UTF-8)
 */
const UA = "LumeStarTV v0.12";
const OS = "https://api.opensubtitles.com/api/v1";
const DIA = 86400, MES = 30 * DIA;

const json = (d, max = DIA) => new Response(JSON.stringify(d), { headers: { "content-type": "application/json; charset=utf-8", "cache-control": `public, max-age=${max}` } });
const num = (v) => (/^\d{1,9}$/.test(v || "") ? v : "");

async function comCache(req, ctx, max, gerar) {
  const cache = caches.default, chave = new Request(new URL(req.url).toString(), { method: "GET" });
  const tem = await cache.match(chave);
  if (tem) return tem;
  const r = await gerar();
  if (r.ok) { const c = new Response(r.clone().body, r); c.headers.set("cache-control", `public, max-age=${max}`); ctx.waitUntil(cache.put(chave, c)); }
  return r;
}

// ---------- busca ----------
async function buscarOS(env, p) {
  if (!env.OS_API_KEY) return [];
  const q = new URLSearchParams({ languages: "pt-br" });
  if (p.tv) { q.set("parent_tmdb_id", p.tmdb); if (p.s) q.set("season_number", p.s); if (p.e) q.set("episode_number", p.e); }
  else q.set("tmdb_id", p.tmdb);
  const r = await fetch(`${OS}/subtitles?${q}`, { headers: { "Api-Key": env.OS_API_KEY, "User-Agent": UA } });
  if (!r.ok) return [];
  const d = await r.json();
  return (d.data || []).flatMap((x) => (x.attributes?.files || []).slice(0, 1).map((f) => ({
    fonte: "os", id: String(f.file_id), nome: (x.attributes.release || f.file_name || "Legenda").slice(0, 90),
    idioma: x.attributes.language || "pt-br", baixadas: x.attributes.download_count || 0,
  })));
}

async function buscarSubdl(env, p) {
  if (!env.SUBDL_API_KEY) return [];
  const q = new URLSearchParams({ api_key: env.SUBDL_API_KEY, tmdb_id: p.tmdb, type: p.tv ? "tv" : "movie", languages: "BR_PT,PT" });
  if (p.tv && p.s) q.set("season_number", p.s);
  if (p.tv && p.e) q.set("episode_number", p.e);
  const r = await fetch(`https://api.subdl.com/api/v1/subtitles?${q}`, { headers: { "User-Agent": UA } });
  if (!r.ok) return [];
  const d = await r.json();
  return (d.subtitles || []).filter((x) => x.url).map((x) => ({
    fonte: "subdl", id: String(x.url).replace(/^.*\/subtitle\//, "").replace(/[^\w.-]/g, ""), nome: (x.release_name || x.name || "Legenda").slice(0, 90),
    idioma: x.lang || x.language || "pt", baixadas: 0,
  }));
}

// ---------- download ----------
async function tokenOS(env) {
  if (!env.OS_USER || !env.OS_PASS) return "";
  const r = await fetch(`${OS}/login`, { method: "POST", headers: { "Api-Key": env.OS_API_KEY, "User-Agent": UA, "Content-Type": "application/json" }, body: JSON.stringify({ username: env.OS_USER, password: env.OS_PASS }) });
  return r.ok ? ((await r.json()).token || "") : "";
}

async function baixarOS(env, id) {
  const tok = await tokenOS(env);
  const r = await fetch(`${OS}/download`, {
    method: "POST",
    headers: { "Api-Key": env.OS_API_KEY, "User-Agent": UA, "Content-Type": "application/json", ...(tok ? { Authorization: "Bearer " + tok } : {}) },
    body: JSON.stringify({ file_id: Number(id), sub_format: "srt" }),
  });
  if (r.status === 406) return { erro: "cota do dia acabou", status: 429 };
  if (!r.ok) return { erro: "a fonte recusou (" + r.status + ")", status: 502 };
  const { link } = await r.json();
  const f = await fetch(link, { headers: { "User-Agent": UA } });
  return f.ok ? { bytes: new Uint8Array(await f.arrayBuffer()) } : { erro: "falhou ao baixar", status: 502 };
}

async function baixarSubdl(id) {
  const r = await fetch(`https://dl.subdl.com/subtitle/${id}`, { headers: { "User-Agent": UA } });
  if (!r.ok) return { erro: "falhou ao baixar", status: 502 };
  const zip = new Uint8Array(await r.arrayBuffer());
  const srt = await primeiroSrt(zip);
  return srt ? { bytes: srt } : { erro: "o arquivo não tinha legenda .srt", status: 404 };
}

/** Lê o diretório central do ZIP e devolve o primeiro .srt (ou .vtt) descompactado. */
async function primeiroSrt(z) {
  const dv = new DataView(z.buffer, z.byteOffset, z.byteLength);
  let fim = -1;
  for (let i = z.length - 22; i >= Math.max(0, z.length - 65557); i--) if (dv.getUint32(i, true) === 0x06054b50) { fim = i; break; }
  if (fim < 0) return null;
  let p = dv.getUint32(fim + 16, true);
  const n = dv.getUint16(fim + 10, true);
  for (let k = 0; k < n && p + 46 <= z.length; k++) {
    if (dv.getUint32(p, true) !== 0x02014b50) break;
    const metodo = dv.getUint16(p + 10, true), tam = dv.getUint32(p + 20, true);
    const ln = dv.getUint16(p + 28, true), le = dv.getUint16(p + 30, true), lc = dv.getUint16(p + 32, true), off = dv.getUint32(p + 42, true);
    const nome = new TextDecoder().decode(z.subarray(p + 46, p + 46 + ln)).toLowerCase();
    p += 46 + ln + le + lc;
    if (!/\.(srt|vtt)$/.test(nome)) continue;
    const ini = off + 30 + dv.getUint16(off + 26, true) + dv.getUint16(off + 28, true);
    const dados = z.subarray(ini, ini + tam);
    if (metodo === 0) return dados;
    if (metodo !== 8) continue;
    const s = new Blob([dados]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
    return new Uint8Array(await new Response(s).arrayBuffer());
  }
  return null;
}

/** Legendas brasileiras antigas vêm em Windows-1252: converte para UTF-8. */
function paraUtf8(b) {
  try { return new TextDecoder("utf-8", { fatal: true }).decode(b); } catch { return new TextDecoder("windows-1252").decode(b); }
}

export async function legendas(req, env, ctx) {
  const url = new URL(req.url);
  // o reprodutor de vídeo não manda cabeçalho próprio: a marca do app também vale na própria URL (k=)
  if (req.headers.get("x-lume") !== "lumestartv-1" && url.searchParams.get("k") !== "lumestartv-1") return new Response("recusado", { status: 403 });
  if (url.pathname === "/legendas") {
    const p = { tmdb: num(url.searchParams.get("tmdb")), tv: url.searchParams.get("tv") === "1", s: num(url.searchParams.get("s")), e: num(url.searchParams.get("e")) };
    if (!p.tmdb) return new Response("falta o tmdb", { status: 400 });
    if (!env.OS_API_KEY && !env.SUBDL_API_KEY) return json({ opcoes: [], aviso: "sem chave de legendas no servidor" }, 60);
    return comCache(req, ctx, DIA, async () => {
      const [a, b] = await Promise.all([buscarOS(env, p).catch(() => []), buscarSubdl(env, p).catch(() => [])]);
      const opcoes = [...a.sort((x, y) => y.baixadas - x.baixadas), ...b].slice(0, 12);
      return json({ opcoes });
    });
  }
  if (url.pathname === "/legenda") {
    const fonte = url.searchParams.get("fonte"), id = (url.searchParams.get("id") || "").replace(/[^\w.-]/g, "").slice(0, 80);
    if (!id || !["os", "subdl"].includes(fonte)) return new Response("pedido inválido", { status: 400 });
    return comCache(req, ctx, MES, async () => {
      const r = fonte === "os" ? await baixarOS(env, id) : await baixarSubdl(id);
      if (!r.bytes) return new Response(r.erro, { status: r.status });
      return new Response(paraUtf8(r.bytes), { headers: { "content-type": "application/x-subrip; charset=utf-8" } });
    });
  }
  return new Response("não encontrado", { status: 404 });
}
