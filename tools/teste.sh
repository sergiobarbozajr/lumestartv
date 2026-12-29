#!/bin/bash
# Teste no emulador: abre o LumeStarTV, fotografa a abertura, envia uma lista de teste
# "pelo celular" (como o usuário faria), navega pelas abas e toca um canal.
# Qualquer falha cria teste/falhou.txt.
mkdir -p teste
PKG=com.lumestar.tv
# repositório privado: o endereço "raw" do GitHub dá 404 para o emulador; a lista de teste é servida pela própria máquina do CI
# (10.0.2.2 é o computador visto de dentro do emulador)
(cd tools && exec timeout 50m python3 -m http.server 8099 --bind 0.0.0.0 < /dev/null > /dev/null 2>&1 &) ; sleep 1
LISTA="http://10.0.2.2:8099/teste-lista.m3u"
shot() { adb exec-out screencap -p > "teste/$1.png" 2>/dev/null || true; }
etapa() { echo "::notice::[$(( ($(date +%s) - T0) / 60 )) min] $1"; }
T0=$(date +%s)
key() { adb shell input keyevent "$1"; sleep "${2:-0.6}"; }
# o registro é limpo a cada etapa; sem guardar as quedas antes, o app podia fechar no meio do percurso e ninguém ficar sabendo
limpa() { adb logcat -b crash -d -v time 2>/dev/null | grep -v "^---------" >> teste/quedas.txt; adb logcat -c; }
# o Android do emulador às vezes reinicia sozinho e o app some junto: parece queda do app, mas o processo do sistema troca de número
SISTEMA=$(adb shell pidof system_server | tr -d '\r')
mesmoAndroid() {
  local agora; agora=$(adb shell pidof system_server | tr -d '\r'); [ "$agora" = "$SISTEMA" ] && return 0
  { echo "=== o Android reiniciou ($SISTEMA → $agora) em: $1"; adb logcat -b crash -d -v time | tail -80; } >> teste/saiu_da_tela.txt; SISTEMA=$agora
  echo "FALHOU o Android do emulador reiniciou em: $1 (não foi o app que saiu; rodar de novo)" >> teste/resumo_extra.txt; echo "o Android do emulador reiniciou em: $1 (rodar de novo; motivo em saiu_da_tela.txt)" >> teste/falhou.txt; return 1
}
# o app continua na tela? Se saiu, guarda o registro inteiro e o motivo que o Android anotou (ApplicationExitInfo)
naTela() {
  adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity|ResumedActivity:" | grep -q "$PKG" && return 0
  mesmoAndroid "$1" || return 1
  { echo "=== saiu da tela em: $1"; adb shell dumpsys activity exit-info $PKG | head -60; echo "--- registro"; adb logcat -d -v time | tail -400; } >> teste/saiu_da_tela.txt
  echo "FALHOU o app saiu da tela em: $1" >> teste/resumo_extra.txt; echo "o app saiu da tela em: $1" >> teste/falhou.txt; return 1
}

adb install -r $( [ -f LumeStarTV-teste.apk ] && echo LumeStarTV-teste.apk || echo LumeStarTV.apk ) > teste/instalar.txt 2>&1 || { echo "nao instalou" > teste/falhou.txt; exit 0; }
limpa
adb shell am start -n $PKG/.MainActivity --es modo tv > /dev/null
START=$(date +%s%N)
for i in $(seq -w 1 14); do
  sleep 0.9
  shot "abertura_$i"
  echo "abertura_$i $(( ($(date +%s%N) - START) / 1000000 )) ms" >> teste/tempos.txt
done
sleep 5
shot "inicio_vazio"
adb shell dumpsys gfxinfo $PKG reset > /dev/null 2>&1 || true
abre() { adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --ez sem_abertura true --es modo tv "$@" > /dev/null; sleep 6; }
cel() { adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --ez sem_abertura true --es modo celular "$@" > /dev/null; sleep 7; }
toque() { adb shell input tap "$1" "$2"; sleep "${3:-1.2}"; }

# ---- linha de base (Fase 0): tamanho por arquitetura e abertura a frio. Só medida (o emulador não tem placa de vídeo);
#      os números de verdade vêm dos aparelhos, no painel. Serve para comparar uma versão com a outra.
etapa "linha de base (Fase 0): tamanho do APK por arquitetura e abertura a frio"
APKT=$( [ -f LumeStarTV-teste.apk ] && echo LumeStarTV-teste.apk || echo LumeStarTV.apk )
tam() { unzip -v "$APKT" | awk -v d="lib/$1/" 'index($8,d)==1{s+=$3} END{print s+0}'; }
TOT=$(stat -c%s "$APKT"); A64=$(tam arm64-v8a); V7=$(tam armeabi-v7a); X64=$(tam x86_64)
mb() { awk -v b="$1" 'BEGIN{printf "%.1f MB", b/1048576}'; }
{ echo "linha de base: APK $(mb $TOT) (arm64 $(mb $A64) · armeabi-v7a $(mb $V7)$( [ "$X64" -gt 0 ] && echo " · x86_64 de teste $(mb $X64)"))"
  NIVEL=$( [ "$A64" -gt 0 ] && [ "$V7" -eq 0 ] && echo full || echo lite )
  echo "linha de base: APK publicável deste nível ($NIVEL) ≈ $(mb $((TOT - X64)))"; } >> teste/resumo_extra.txt
PRIMEIRA=$(adb logcat -d -s LumeStar:I | grep -m1 "abertura a frio" | sed 's/.*abertura a frio: //')
FRIAS=""
for i in 1 2 3; do
  adb shell am force-stop $PKG; sleep 1; limpa
  W=$(adb shell am start -W -n $PKG/.MainActivity --ez sem_abertura true --es modo tv | tr -d '\r' | sed -n 's/^TotalTime: //p')
  sleep 4; Q=$(adb logcat -d -s LumeStar:I | grep -m1 "abertura a frio" | sed 's/.*abertura a frio: //')
  FRIAS="$FRIAS ${Q:-?}(sistema ${W:-?} ms)"
done
echo "linha de base: abertura a frio no emulador: primeira após instalar ${PRIMEIRA:-?} ·$FRIAS (meta em aparelho: lite < 1500 ms, full < 1200 ms)" >> teste/resumo_extra.txt

etapa "'Enviar pelo celular': abre Configurações › Contas IPTV (lig"
# "Enviar pelo celular": abre Configurações › Contas IPTV (liga a página na rede) e envia a lista de teste
# vai direto a Contas IPTV pelo atalho de teste (como em "cabeçalhos por canal"): pelas setas, a tela às vezes ainda montava
abre --es pagina cfg:contas; sleep 3
shot "config_contas"
adb forward tcp:8765 tcp:8765
URLQ=$(python3 -c "import urllib.parse,sys;print(urllib.parse.quote(sys.argv[1],safe=''))" "$LISTA")
for t in 1 2 3; do
  curl -s -m 15 -d "tipo=lista&nome=Lista+de+teste&url=$URLQ" http://127.0.0.1:8765/ > teste/celular_resposta.html && grep -q "Enviado" teste/celular_resposta.html && break
  echo "tentativa $t sem resposta" >> teste/celular_tentativas.txt; adb shell netstat -ltn 2>/dev/null | grep 8765 >> teste/celular_tentativas.txt
  # reabre Contas IPTV esperando mais a cada tentativa
  abre --es pagina cfg:contas; sleep $((3 + t * 3)); adb forward tcp:8765 tcp:8765
done
grep -q "Enviado" teste/celular_resposta.html && echo "celular: enviado" >> teste/resumo_extra.txt || echo "celular: FALHOU" >> teste/resumo_extra.txt
etapa "imagem do tema Anime enviada pelo 'celular' (formulário com "
# imagem do tema Anime enviada pelo "celular" (formulário com arquivo)
python3 - <<'PY'
import zlib, struct
W, H = 640, 360
rows = bytearray()
for y in range(H):
    rows.append(0)
    for x in range(W):
        t = x / W
        r, g, b = int(26 + (232 - 26) * t), int(58 + (112 - 58) * t), int(138 + (42 - 138) * t)
        if (x - 210) ** 2 + (y - 165) ** 2 < 60 ** 2: r, g, b = 127, 214, 255
        rows += bytes((r, g, b))
def chunk(k, d): return struct.pack('>I', len(d)) + k + d + struct.pack('>I', zlib.crc32(k + d) & 0xffffffff)
png = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', W, H, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(bytes(rows), 6)) + chunk(b'IEND', b'')
open('teste/tema.png', 'wb').write(png)
PY
curl -s -m 30 -F "imagem=@teste/tema.png;type=image/png" http://127.0.0.1:8765/ > teste/tema_resposta.html
grep -q "Imagem recebida" teste/tema_resposta.html && echo "tema anime: recebido" >> teste/resumo_extra.txt || echo "tema anime: FALHOU" >> teste/resumo_extra.txt
sleep 2; shot "tema_anime"
sleep 20
shot "lista_recebida"

for p in inicio aovivo filmes series lancamentos lista pesquisa; do abre --es pagina $p; shot "pagina_$p"; done
abre --es pagina aovivo
key KEYCODE_DPAD_RIGHT 1.5
shot "aovivo_foco"
key KEYCODE_DPAD_CENTER 1
sleep 14
shot "reproduzindo_canal"
sleep 6; key KEYCODE_DPAD_UP 3
shot "canal_seguinte_tv"
key KEYCODE_BACK 2
abre --es pagina series
key KEYCODE_DPAD_RIGHT 1.2
key KEYCODE_DPAD_CENTER 3
shot "serie_detalhe"
key KEYCODE_BACK 1.5
abre --es pagina filmes
key KEYCODE_DPAD_RIGHT 1.2
key KEYCODE_DPAD_CENTER 3
shot "filme_detalhe"
key KEYCODE_BACK 1.5
abre --es abrir "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/720/Big_Buck_Bunny_720_10s_1MB.mp4"
sleep 4
shot "reproduzindo_filme"
key KEYCODE_DPAD_CENTER 1.5
shot "filme_pausado"
# ▼ chega na linha do tempo; ▶ ▶ escolhe o momento (o balão mostra) e o vídeo vai para lá sozinho
key KEYCODE_DPAD_DOWN 0.4; key KEYCODE_DPAD_LEFT 0.1; key KEYCODE_DPAD_RIGHT 0.2; shot "player_escolhendo_momento"
sleep 1; key KEYCODE_DPAD_UP 0.4
# ◀ ◀ sai da barra para o trilho (cai em Sair, o mais perto); ▲ sobe pelas ferramentas
for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT 0.3; done
for i in 1 2 3; do key KEYCODE_DPAD_UP 0.3; done; key KEYCODE_DPAD_CENTER 1.5
shot "player_painel_legendas"
key KEYCODE_BACK 0.6; key KEYCODE_DPAD_UP 0.3; key KEYCODE_DPAD_CENTER 1.5
shot "player_painel_som"
key KEYCODE_BACK 0.6; key KEYCODE_DPAD_UP 0.3; key KEYCODE_DPAD_UP 0.3; key KEYCODE_DPAD_CENTER 1.5
shot "player_painel_imagem"
sleep 9; shot "player_painel_sumiu"
key KEYCODE_DPAD_UP 1; shot "player_painel_voltou"
key KEYCODE_BACK 1; key KEYCODE_BACK 1; key KEYCODE_BACK 1.5
etapa "configurações novas da entrega 3"
# configurações novas da entrega 3
abre --es pagina config
key KEYCODE_DPAD_RIGHT 1
for i in $(seq 1 12); do key KEYCODE_DPAD_UP 0.3; done
key KEYCODE_DPAD_DOWN 1   # pula "Minha conta" (1º item) e para em Contas IPTV
key KEYCODE_DPAD_DOWN 0.4; key KEYCODE_DPAD_DOWN 1.5
shot "config_tmdb"
key KEYCODE_DPAD_DOWN 1
shot "config_transmissao"
for i in 1 2 3; do key KEYCODE_DPAD_DOWN 0.4; done
sleep 0.6; shot "config_video"
for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_DOWN 0.4; done
sleep 2; shot "config_rede"
key KEYCODE_DPAD_UP 0.4; key KEYCODE_DPAD_UP 0.4; key KEYCODE_DPAD_UP 0.4; key KEYCODE_DPAD_UP 0.4
sleep 1; shot "config_tema"
key KEYCODE_DPAD_RIGHT 0.5; key KEYCODE_DPAD_RIGHT 0.5; key KEYCODE_DPAD_CENTER 1.5
shot "tema_aurora_config"
abre --es pagina inicio
shot "tema_aurora_inicio"
abre --es pagina aovivo
sleep 30; shot "aovivo_fotos"
abre --es pagina filmes
sleep 4; shot "filmes_modelos"
abre --es pagina radio
sleep 6; shot "radio"
etapa "Rádio: abas, tela de reprodução e o layout do celular em pé "
# Rádio: abas, tela de reprodução e o layout do celular em pé (toque)
abre --es pagina radio --es radio INTERNACIONAL
sleep 20; shot "radio_internacional"
abre --es pagina radio --es radio MUNDO
sleep 8; shot "radio_mundo_1"; sleep 2; shot "radio_mundo_2"
abre --es pagina radio --es radio reproducao
sleep 6; shot "radio_reproducao"
# os blocos ficam escondidos: seta para a direita chega no botão Opções e OK mostra
key KEYCODE_DPAD_RIGHT 1; key KEYCODE_DPAD_CENTER 2; shot "radio_reproducao_blocos"
abre --es pagina modelos
sleep 4; shot "modelos_galeria"
abre --es pagina assistente
sleep 3; shot "assistente_ia_1"; sleep 2.5; shot "assistente_ia_2"
etapa "celular como controle: página de pareamento abre e tecla sem"
# celular como controle: página de pareamento abre e tecla sem código é recusada
adb forward tcp:8765 tcp:8765
curl -s -m 10 http://127.0.0.1:8765/controle | grep -q "Controle pelo celular" && echo "controle: pagina ok" >> teste/resumo_extra.txt || echo "controle: pagina FALHOU" >> teste/resumo_extra.txt
[ "$(curl -s -m 10 -o /dev/null -w '%{http_code}' -d k=ok http://127.0.0.1:8765/tecla)" = "403" ] && echo "controle: sem codigo recusado" >> teste/resumo_extra.txt || echo "controle: seguranca FALHOU" >> teste/resumo_extra.txt
abre --es pagina cfg:celular
sleep 2; shot "config_celular"
abre --es pagina streaming
sleep 3; shot "streaming_logos"
abre --es pagina cfg:sobre
sleep 3; shot "config_sobre"
abre --es pagina cfg:ai
sleep 3; shot "config_ia"
for u in https://dash.akamaized.net/akamai/streamroot/050714/Spring_4Ktest.mpd https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_adv_example_hevc/master.m3u8; do echo "$u $(curl -s -o /dev/null -w '%{http_code}' $u)"; done > teste/url4k.txt
abre --es abrir desempenho
sleep 55; shot "teste_desempenho"
adb logcat -d | grep -iE "FATAL|VideoFrameProcessingException|PixelCopy" | tail -8 > teste/desempenho.txt
abre --es pagina inicio
adb logcat -d | grep -iE "ExoPlayer|MediaCodec.*(error|fail)|PlaybackException" | tail -20 > teste/player_log.txt

etapa "cabeçalhos por canal (listas do LumeStar Studio): User-Agent"
# ---- cabeçalhos por canal (listas do LumeStar Studio): User-Agent/Referer em M3U, JSON e formato Kodi ----
mkdir -p cab/hls cab/listas
which ffmpeg > /dev/null || sudo apt-get install -y -qq ffmpeg > /dev/null
ffmpeg -loglevel error -f lavfi -i testsrc=size=640x360:rate=25 -f lavfi -i sine=frequency=440 -t 12 -c:v libx264 -preset veryfast -g 50 -c:a aac -f hls -hls_time 2 -hls_list_size 0 cab/hls/index.m3u8
ffmpeg -loglevel error -f lavfi -i color=c=orange:s=300x450 -frames:v 1 cab/capa.png
S=http://127.0.0.1:8098
cat > cab/listas/studio.m3u <<M3U
#EXTM3U
#EXTINF:-1 tvg-logo="" group-title="Studio",Canal Referer M3U
#EXTVLCOPT:http-referrer=https://lumestar.test/
$S/ref/m3u/index.m3u8
#EXTINF:-1 tvg-logo="" group-title="Studio",Canal UA M3U
#EXTVLCOPT:http-user-agent=LumeStudio/1.0
$S/ua/m3u/index.m3u8
#EXTINF:-1 tvg-logo="" group-title="Studio",Canal Sem Cabecalho
$S/ref/semcab/index.m3u8
M3U
cat > cab/listas/studio.json <<JSON
[{"nome": "Canal JSON", "url": "$S/both/json/index.m3u8", "grupo": "Studio", "group": "Studio", "referer": "https://lumestar.test/", "user_agent": "LumeStudio/1.0", "capa": "$S/capa.png"}]
JSON
cat > cab/listas/kodi.m3u <<M3U
#EXTM3U
#EXTINF:-1 group-title="Studio",Canal Kodi
$S/both/kodi/index.m3u8|User-Agent=LumeStudio%2F1.0&Referer=https%3A%2F%2Flumestar.test%2F
M3U
: > teste/cabecalhos.log
(python3 tools/servidor_cabecalhos.py "$PWD/cab" "$PWD/teste/cabecalhos.log" > /dev/null 2>&1 &) ; sleep 1
adb reverse tcp:8098 tcp:8098
irContas() {
  # 1ª tentativa: abre direto em Contas IPTV (atalho cfg:contas); nas outras, também pelo controle, com mais espera
  # (o emulador da versão full às vezes ainda está montando a tela quando as setas chegam)
  abre --es pagina cfg:contas; sleep "${1:-3}"
  if [ "${1:-3}" -gt 3 ]; then
    key KEYCODE_DPAD_RIGHT 1
    for i in $(seq 1 14); do key KEYCODE_DPAD_UP 0.3; done
    key KEYCODE_DPAD_DOWN 1   # pula "Minha conta" (1º item) e para em Contas IPTV
    sleep 2
  fi
}
irContas
adb forward tcp:8765 tcp:8765
for l in studio.m3u studio.json kodi.m3u; do
  for t in 1 2 3; do
    r=$(curl -s -m 15 -d "tipo=lista&nome=Studio+$l&url=http%3A%2F%2F127.0.0.1%3A8098%2Flistas%2F$l" http://127.0.0.1:8765/)
    # emulador lento: se a TV ainda não estava em Contas IPTV, volta lá e manda de novo
    echo "$r" | grep -q "abra Configurações" || break
    echo "lista $l: a TV não estava em Contas IPTV (tentativa $t)"; irContas $((3 + t * 3))
  done
  sleep 4
done
sleep 10
for c in "Canal Referer M3U" "Canal UA M3U" "Canal JSON" "Canal Kodi" "Canal Sem Cabecalho"; do
  abre --es abrir "'canal:$c'"; sleep 12
  shot "cabecalho_$(echo $c | tr ' ' '_')"
done
abre --es pagina "'pesquisa:Canal JSON'"
sleep 8; shot "cabecalho_capa"
{
  echo "== cabeçalhos por canal =="
  for r in "/ref/m3u/" "/ua/m3u/" "/both/json/" "/both/kodi/"; do
    if grep -q "^200 ${r}.*\.ts " teste/cabecalhos.log; then echo "ok   $r tocou com o cabeçalho certo"; else echo "FALHOU $r não tocou"; echo "cabeçalho por canal: $r não tocou" >> teste/falhou.txt; fi
  done
  if grep -q "^403 /ref/semcab/" teste/cabecalhos.log && ! grep -q "^200 /ref/semcab/" teste/cabecalhos.log; then echo "ok   servidor recusou o canal sem cabeçalho (o teste é válido)"; else echo "FALHOU controle sem cabeçalho"; echo "cabeçalho por canal: o controle sem cabeçalho não foi recusado" >> teste/falhou.txt; fi
  if grep -q "^200 /capa.png" teste/cabecalhos.log; then echo "ok   capa do JSON (campo capa) carregou"; else echo "FALHOU capa"; echo "cabeçalho por canal: a capa do JSON não carregou" >> teste/falhou.txt; fi
} >> teste/resumo_extra.txt

etapa "conversor nativo: vídeo MPEG-2 e áudio AC3 (o emulador não t"
# ---- conversor nativo: vídeo MPEG-2 e áudio AC3 (o emulador não toca nenhum dos dois direto) ----
ffmpeg -loglevel error -f lavfi -i testsrc=size=1280x720:rate=25 -f lavfi -i sine=frequency=330 -t 40 -c:v mpeg2video -q:v 4 -c:a mp2 cab/hls/mpeg2.mp4 || echo "sem mpeg2"
ffmpeg -loglevel error -f lavfi -i testsrc=size=640x360:rate=25 -f lavfi -i sine=frequency=550 -t 40 -c:v libx264 -preset veryfast -c:a ac3 cab/hls/ac3.mp4 || echo "sem ac3"
for v in mpeg2 ac3; do
  limpa
  abre --es abrir "http://127.0.0.1:8098/livre/$v.mp4"; sleep 10
  shot "conversor_${v}_oferta"
  key KEYCODE_DPAD_CENTER 1
  sleep 20; shot "conversor_${v}_convertendo"
  for i in $(seq 1 60); do adb logcat -d | grep -q "conversor: tocando o vídeo convertido" && break; sleep 3; done
  sleep 4; shot "conversor_${v}_tocando"
  adb logcat -d | grep -E "LumeStar|ffmpeg-kit|FFmpegKit|Fatal signal|DEBUG   :|AndroidRuntime: FATAL|AndroidRuntime: (java|Caused|\tat)" | grep -iE "conversor|proxy|ffmpeg|fatal|signal|DEBUG|exception|caused|\tat " | tail -40 > teste/conversor_$v.txt
  if grep -q "tocando o vídeo convertido" teste/conversor_$v.txt; then echo "ok   conversor $v: converteu e tocou ($(grep -o 'começando com [a-z0-9_]*' teste/conversor_$v.txt | tail -1))" >> teste/resumo_extra.txt
  else echo "FALHOU conversor $v" >> teste/resumo_extra.txt; echo "conversor: $v não tocou depois de converter" >> teste/falhou.txt; cat teste/conversor_$v.txt >> teste/falhou.txt; fi
done
adb shell pidof $PKG > /dev/null || echo "conversor: o app fechou" >> teste/falhou.txt

etapa "Baixar em 4K: baixar, ampliar no chip e gravar (no emulador, até 1280x720)"
# ---- o caminho inteiro do "Baixar em 4K". O emulador não grava 3840x2160: o app de teste usa 1280x720 como teto ----
ffmpeg -loglevel error -f lavfi -i testsrc=size=640x360:rate=24 -f lavfi -i sine=frequency=440 -t 20 -c:v libx264 -preset veryfast -pix_fmt yuv420p -c:a aac cab/hls/k4_aac.mp4 || echo "sem k4_aac"
ffmpeg -loglevel error -f lavfi -i testsrc=size=640x272:rate=24 -f lavfi -i sine=frequency=550 -t 20 -c:v libx264 -preset veryfast -pix_fmt yuv420p -c:a ac3 cab/hls/k4_ac3.mkv || echo "sem k4_ac3"
for par in "k4_aac.mp4 1280x720" "k4_ac3.mkv 1280x544"; do
  v=${par% *}; quer=${par#* }   # tamanho próprio de cada filme: o "pronto" do anterior ainda no registro não vale
  limpa
  abre --es baixar4k "http://127.0.0.1:8098/livre/$v"
  for i in $(seq 1 60); do adb logcat -d | grep -qE "4k: (pronto $quer|não deu)" && break; sleep 3; done
  adb logcat -d | grep -E "LumeStar|Transformer|ExportException|MediaMuxer" | grep -iE "4k:|export|muxer|caused" | tail -30 > teste/quatro_$v.txt
  if grep -q "4k: pronto $quer" teste/quatro_$v.txt; then echo "ok   4K $v: $(grep -o '4k: .*' teste/quatro_$v.txt | tr '\n' ' ')" >> teste/resumo_extra.txt
  else echo "FALHOU 4K $v" >> teste/resumo_extra.txt; echo "4K: $v não converteu" >> teste/falhou.txt; cat teste/quatro_$v.txt >> teste/falhou.txt; fi
done
adb shell pidof $PKG > /dev/null || echo "4K: o app fechou" >> teste/falhou.txt

etapa "lista gigante (como a de um usuário real): 40 mil filmes/sér"
# lista gigante (como a de um usuário real): 40 mil filmes/séries e 5 mil canais
python3 - <<'PY'
import random
random.seed(7)
g=["Ação","Comédia","Drama","Terror","Animação","Documentário","Romance","Ficção"]
with open("grande.m3u","w") as f:
    f.write("#EXTM3U\n")
    for i in range(5000):
        f.write(f'#EXTINF:-1 tvg-logo="" group-title="Canais | {g[i%8]}",Canal {i} HD\nhttp://127.0.0.1:9/live/{i}.m3u8\n')
    for i in range(40000):
        y=1980+i%45
        f.write(f'#EXTINF:-1 tvg-logo="" group-title="Filmes | {g[i%8]}",Filme Teste {i} ({y}) [4K] Dublado\nhttp://127.0.0.1:9/movie/{i}.mp4\n')
PY
(python3 -m http.server 8099 > /dev/null 2>&1 &) ; sleep 1
adb reverse tcp:8099 tcp:8099
abre --es pagina config
key KEYCODE_DPAD_RIGHT 1
for i in $(seq 1 14); do key KEYCODE_DPAD_UP 0.3; done
key KEYCODE_DPAD_DOWN 1   # pula "Minha conta" (1º item) e para em Contas IPTV
sleep 2
adb forward tcp:8765 tcp:8765
curl -s -m 15 -d "tipo=lista&nome=Gigante&url=http%3A%2F%2F127.0.0.1%3A8099%2Fgrande.m3u" http://127.0.0.1:8765/ > /dev/null
sleep 40
shot "grande_lista"
limpa
abre --es pagina inicio
sleep 8
shot "grande_inicio"
key KEYCODE_DPAD_RIGHT 1; key KEYCODE_DPAD_DOWN 1; key KEYCODE_DPAD_DOWN 1
shot "grande_navegando"
abre --es pagina filmes
sleep 4
shot "grande_filmes"
etapa "diagnóstico de navegação: em cada aba do menu, direita entra"
# ---------- diagnóstico de navegação: em cada aba do menu, direita entra no conteúdo e voltar devolve ao mesmo item
ultimo() { adb logcat -d | grep "LumeStar: foco:" | tail -1 | sed 's/.*foco: //'; }
limpa
abre --es pagina inicio
case "$(ultimo)" in "menu "*) ;; *) key KEYCODE_BACK 1 ;; esac
: > teste/diag_nav.txt; travou=""
for i in $(seq 1 20); do
  m=$(ultimo)
  case "$m" in "menu sair"*|"") break ;; esac
  key KEYCODE_DPAD_RIGHT 1.3; c=$(ultimo)
  key KEYCODE_BACK 1; v=$(ultimo)
  echo "$m  →  $c  ←  $v" >> teste/diag_nav.txt
  case "$c" in "menu "*) travou="$travou ${m#menu }" ;; esac
  key KEYCODE_DPAD_DOWN 0.9
done
shot "diag_nav_fim"
adb logcat -d -v time | grep "LumeStar" | grep -E "foco|versões|notícias" > teste/diag_nav_tempo.txt   # quando cada foco aconteceu: mostra quem devolveu o foco ao menu
if [ -n "$travou" ]; then
  echo "FALHOU diagnóstico: o foco ficou preso no menu em:$travou" >> teste/resumo_extra.txt; echo "navegação: foco preso no menu em:$travou" >> teste/falhou.txt
else echo "ok   diagnóstico: menu → conteúdo → menu em $(wc -l < teste/diag_nav.txt) abas" >> teste/resumo_extra.txt; fi
etapa "filtro de catálogo em Filmes: destaque → bloquinho → abre a "
# filtro de catálogo em Filmes: destaque → bloquinho → abre a lista → escolhe o 2º streaming
limpa
abre --es pagina filmes
# emulador lento: espera o catálogo ficar pronto (até 45 s) antes de mexer, senão Filmes ainda está vazio
for i in $(seq 1 45); do adb logcat -d | grep -q "versões agrupadas" && break; sleep 1; done; sleep 2
case "$(ultimo)" in "menu "*) key KEYCODE_DPAD_RIGHT 1.3 ;; esac
for i in 1 2 3; do case "$(ultimo)" in "chip ▾"*) break ;; esac; key KEYCODE_DPAD_DOWN 0.9; done
key KEYCODE_DPAD_CENTER 1.2; key KEYCODE_DPAD_DOWN 0.6; key KEYCODE_DPAD_DOWN 0.6; key KEYCODE_DPAD_CENTER 1.5
shot "diag_filtro"
adb logcat -d | grep -E "LumeStar: (foco|filtro):" > teste/diag_filtro.txt
if grep -q "filtro: aberto" teste/diag_filtro.txt && grep -q "filtro: escolhido" teste/diag_filtro.txt; then
  echo "ok   diagnóstico: filtro abriu e escolheu $(grep 'filtro: escolhido' teste/diag_filtro.txt | tail -1 | sed 's/.*escolhido //')" >> teste/resumo_extra.txt
else echo "FALHOU diagnóstico: filtro do catálogo não abriu ou não escolheu" >> teste/resumo_extra.txt; echo "filtro: não abriu ou não escolheu" >> teste/falhou.txt; fi
# volta o filtro para a 1ª opção (todos): senão a navegação abaixo roda numa categoria pequena (ex.: "Outros · 5", uma fileira só)
# depois de escolher, o último foco registrado é a opção ("filtro X"): o chip volta a ter o foco sem registrar de novo
case "$(ultimo)" in "chip ▾"*|"filtro "*) key KEYCODE_DPAD_CENTER 1.2; for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP 0.3; done; key KEYCODE_DPAD_CENTER 1.5 ;; esac
key KEYCODE_BACK 1
naTela "Voltar depois de escolher o filtro em Filmes"

etapa "navegação em Filmes: descer várias fileiras não pode levar o"
# navegação em Filmes: descer várias fileiras não pode levar o foco para o menu da esquerda
limpa
key KEYCODE_DPAD_RIGHT 1.2
for i in $(seq 1 6); do key KEYCODE_DPAD_RIGHT 0.35; done
shot "nav_filmes_1"
for i in $(seq 1 10); do key KEYCODE_DPAD_DOWN 0.7; done
shot "nav_filmes_descendo"
for i in $(seq 1 4); do key KEYCODE_DPAD_UP 0.7; done
shot "nav_filmes_subindo"
adb logcat -d | grep "LumeStar: foco:" > teste/nav_filmes.txt
if grep -q "foco: menu" <(sed -n '/foco: cartão/,$p' teste/nav_filmes.txt); then
  echo "FALHOU navegação: descendo em Filmes o foco foi para o menu" >> teste/resumo_extra.txt; echo "navegação: descendo em Filmes o foco caiu no menu da esquerda" >> teste/falhou.txt
elif [ "$(grep -c 'foco: cartão' teste/nav_filmes.txt)" -lt 6 ]; then
  echo "FALHOU navegação: descendo em Filmes o foco não passou pelas fileiras" >> teste/resumo_extra.txt; echo "navegação: descendo em Filmes o foco ficou parado ($(grep -c 'foco: cartão' teste/nav_filmes.txt) cartões)" >> teste/falhou.txt
else echo "ok   navegação em Filmes: desceu e subiu sem cair no menu ($(grep -c 'foco: cartão' teste/nav_filmes.txt) cartões)" >> teste/resumo_extra.txt; fi
grep -q "foco: cartão" teste/nav_filmes.txt || { echo "navegação: nenhum cartão recebeu foco em Filmes" >> teste/falhou.txt; }

etapa "filtro e Voltar, 6 vezes: o app tem de continuar na tela"
# uma vez no emulador o app saiu para a tela inicial neste percurso; repetido, a falha aparece com a prova junto
for vez in 1 2 3 4 5 6; do
  limpa; abre --es pagina filmes
  for i in $(seq 1 30); do adb logcat -d | grep -q "versões agrupadas" && break; sleep 1; done; sleep 1
  key KEYCODE_DPAD_RIGHT 1.3
  for i in 1 2 3; do case "$(ultimo)" in "chip ▾"*) break ;; esac; key KEYCODE_DPAD_DOWN 0.9; done
  key KEYCODE_DPAD_CENTER 1.2; key KEYCODE_DPAD_DOWN 0.6; key KEYCODE_DPAD_CENTER 1.5   # abre e escolhe
  key KEYCODE_DPAD_CENTER 1.2; for i in 1 2 3 4; do key KEYCODE_DPAD_UP 0.3; done; key KEYCODE_DPAD_CENTER 1.5   # volta para "Todos"
  key KEYCODE_BACK 1
  naTela "filtro e Voltar, vez $vez" || break
  [ "$vez" = 6 ] && echo "ok   filtro e Voltar: 6 vezes sem sair da tela" >> teste/resumo_extra.txt
done

etapa "fluidez (regra de aprendizagem): em Início, Filmes e Séries,"
# fluidez (regra de aprendizagem): em Início, Filmes e Séries, anda pelos cartões e depois fica parado;
# o cartão em foco não pode se mexer sozinho (tremor) e o foco não pode pular sem tecla
limpa
: > teste/fluidez.txt
for pg in inicio filmes series; do
  abre --es pagina $pg
  case "$(ultimo)" in "menu "*) key KEYCODE_DPAD_RIGHT 1.2 ;; esac
  for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_DOWN 0.8; done
  for i in 1 2 3 4 5; do key KEYCODE_DPAD_RIGHT 0.5; done
  antes=$(adb logcat -d | grep -c "LumeStar: foco:")
  sleep 12                                   # parado: nada pode se mexer
  depois=$(adb logcat -d | grep -c "LumeStar: foco:")
  [ "$depois" -gt "$antes" ] && echo "fluidez: o foco pulou sozinho $((depois - antes))x em $pg" >> teste/fluidez.txt
  for i in 1 2 3; do key KEYCODE_DPAD_UP 0.8; done
  sleep 4
  shot "fluidez_$pg"
done
adb logcat -d | grep "LumeStar: fluidez:" | sed 's/.*LumeStar: //' >> teste/fluidez.txt
if [ -s teste/fluidez.txt ]; then
  echo "FALHOU fluidez: $(wc -l < teste/fluidez.txt) tremor(es) — $(sort teste/fluidez.txt | uniq -c | head -3 | tr '\n' ';')" >> teste/resumo_extra.txt
  echo "fluidez: $(wc -l < teste/fluidez.txt) tremor(es): $(head -2 teste/fluidez.txt | tr '\n' ';')" >> teste/falhou.txt
else echo "ok   fluidez: Início, Filmes e Séries sem tremor nem pulo de foco" >> teste/resumo_extra.txt; fi
adb logcat -d | grep -E "ANR in|FATAL|Skipped [0-9]{3,} frames" > teste/grande_problemas.txt
if grep -q "ANR in\|FATAL" teste/grande_problemas.txt; then echo "lista grande: travou ou fechou" >> teste/falhou.txt; cat teste/grande_problemas.txt >> teste/falhou.txt; fi
adb shell pidof $PKG > /dev/null || echo "lista grande: o app fechou" >> teste/falhou.txt

adb shell dumpsys gfxinfo $PKG > teste/gfx_total.txt 2>&1 || true
etapa "tema com foto (como no AstroLume) e Movimento 60 Hz"
# tema com foto (como no AstroLume) e Movimento 60 Hz
abre --es tema galaxia --es pagina inicio
sleep 3; shot "tema_galaxia_inicio"
abre --es pagina config
key KEYCODE_DPAD_RIGHT 1
sleep 1; shot "tema_galaxia_config"
abre --es abrir "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/720/Big_Buck_Bunny_720_10s_1MB.mp4"
sleep 7; key KEYCODE_DPAD_CENTER 1; shot "filme_ia_cena"
adb logcat -d | grep -iE "VideoFrameProcessingException|AiSharpen|GlUtil" | tail -5 > teste/ia_cena.txt
for t in neon samurai doutor cacador elfa goblin cogumelo; do abre --es tema $t --es pagina filmes; sleep 3; shot "tema_${t}_filmes"; done
abre --es tema cosmos --es pagina inicio

etapa "versão de celular (toque) ----"
# ---- versão de celular (toque) ----
adb shell settings put system accelerometer_rotation 0
cel
shot "celular_inicio"
cel --es pagina aovivo
shot "celular_aovivo"
toque 300 500 4
read W2 H2 <<< $(adb shell wm size | grep -oE "[0-9]+x[0-9]+" | tail -1 | tr x ' ')
toque $((H2*9/10)) $((W2/2)) 3
shot "canal_seguinte_celular"
cel --es pagina series
shot "celular_series"
read W H <<< $(adb shell wm size | grep -oE "[0-9]+x[0-9]+" | tail -1 | tr x ' ')
toque $((W/6)) $((H*35/100)) 2
shot "celular_detalhe"
for modo in tv celular; do
etapa "diagnóstico completo do Assistente IA no modo $modo (o app anda sozinho e gera o relatório)"
limpa
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --ez sem_abertura true --es modo $modo --ez diagnostico true > /dev/null
for i in $(seq 1 96); do adb logcat -d | grep -q "diagnóstico: pronto" && break; sleep 5; done
adb logcat -d -v raw -s LumeStar | sed -n '/diagnóstico: pronto/,$p' > teste/diagnostico_$modo.txt
shot "diagnostico_assistente_$modo"
if grep -q "diagnóstico: pronto" teste/diagnostico_$modo.txt && grep -q "FLUIDEZ" teste/diagnostico_$modo.txt && grep -q "REPRODUÇÃO" teste/diagnostico_$modo.txt; then
  echo "ok   diagnóstico completo do Assistente ($modo): $(head -1 teste/diagnostico_$modo.txt | sed 's/.*pronto //')" >> teste/resumo_extra.txt
  grep -E "^(⚠|✓)" teste/diagnostico_$modo.txt | head -12 | sed 's/^/     /' >> teste/resumo_extra.txt
else
  adb logcat -d -v time -s LumeStar AndroidRuntime | tail -40 > teste/diagnostico_${modo}_log.txt
  echo "FALHOU diagnóstico completo do Assistente ($modo) não terminou" >> teste/resumo_extra.txt; echo "diagnóstico do Assistente ($modo) não terminou em 8 min" >> teste/falhou.txt
fi
done

etapa "rolagem por toque no celular (Filmes e Rádio)"
# rolagem por toque: arrasta a lista para cima e para baixo e mede os quadros atrasados (só medida: o emulador desenha sem placa de vídeo)
for pg in filmes radio; do
  cel --es pagina $pg; sleep 3
  read W H <<< $(adb shell wm size | grep -oE "[0-9]+x[0-9]+" | tail -1 | tr x ' ')
  adb shell dumpsys gfxinfo $PKG reset > /dev/null 2>&1
  for i in 1 2 3 4 5 6; do adb shell input swipe $((W/2)) $((H*8/10)) $((W/2)) $((H*3/10)) 250; sleep 0.7; done
  for i in 1 2 3; do adb shell input swipe $((W/2)) $((H*3/10)) $((W/2)) $((H*8/10)) 250; sleep 0.7; done
  g=$(adb shell dumpsys gfxinfo $PKG 2>/dev/null)
  jk=$(echo "$g" | grep -m1 "Janky frames:" | sed 's/.*Janky frames: *//'); p90=$(echo "$g" | grep -m1 "90th percentile" | sed 's/.*: *//')
  echo "medida rolagem por toque em $pg: quadros atrasados $jk · 90% em até $p90" >> teste/resumo_extra.txt
  shot "rolagem_toque_$pg"
done
etapa "rolagem por toque no tablet (tela grande, toque)"
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --ez sem_abertura true --es modo tv --es pagina filmes > /dev/null; sleep 8
read W H <<< $(adb shell wm size | grep -oE "[0-9]+x[0-9]+" | tail -1 | tr x ' ')
adb shell dumpsys gfxinfo $PKG reset > /dev/null 2>&1
for i in 1 2 3 4 5 6; do adb shell input swipe $((W/2)) $((H*8/10)) $((W/2)) $((H*3/10)) 250; sleep 0.7; done
for i in 1 2 3; do adb shell input swipe $((W/2)) $((H*3/10)) $((W/2)) $((H*8/10)) 250; sleep 0.7; done
g=$(adb shell dumpsys gfxinfo $PKG 2>/dev/null)
echo "medida rolagem por toque no tablet (Filmes): quadros atrasados $(echo "$g" | grep -m1 "Janky frames:" | sed 's/.*Janky frames: *//') · 90% em até $(echo "$g" | grep -m1 "90th percentile" | sed 's/.*: *//')" >> teste/resumo_extra.txt
shot "rolagem_toque_tablet"
cel --es pagina mais
shot "celular_mais"
cel --es pagina cfg:listas
shot "celular_config_listas"
cel --es abrir "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/720/Big_Buck_Bunny_720_10s_1MB.mp4"
sleep 3
shot "celular_video"
etapa "Rádio no celular deitado (tela do emulador) e em pé, 360 dp "
# Rádio no celular deitado (tela do emulador) e em pé, 360 dp — por último, porque muda o tamanho da tela
cel --es pagina radio
sleep 4; shot "radio_celular_deitado"
etapa "celular comum (360 dp de largura): o emulador limita a 640x1"
# celular comum (360 dp de largura): o emulador limita a 640x1280, então a densidade acompanha
adb shell wm size 640x1280; adb shell wm density 284
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --ez sem_abertura true --es modo celular --es pagina radio > /dev/null
sleep 10; shot "radio_celular"
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --ez sem_abertura true --es modo celular --es pagina radio --es radio reproducao > /dev/null
sleep 8; shot "radio_reproducao_celular"
adb shell input swipe 320 1050 320 650 300; sleep 1.5; shot "radio_celular_rolagem"
adb shell wm size reset; adb shell wm density reset; sleep 2

adb logcat -d > teste/logcat.txt 2>&1 || true

{
  echo "== Navegacao pelo controle (GPU simulada do emulador) =="
  grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|99th percentile" teste/gfx_total.txt | head -5
  cat teste/resumo_extra.txt 2>/dev/null
  grep -h "LumeStar" teste/logcat.txt | tail -5
  cat teste/celular_tentativas.txt 2>/dev/null
} > teste/resumo.txt

if ! adb shell pidof $PKG > /dev/null; then echo "o app fechou sozinho" >> teste/falhou.txt; fi
mesmoAndroid "algum ponto do teste"
limpa; adb shell dumpsys activity exit-info $PKG > teste/saidas.txt 2>/dev/null
if grep -qE "Process: $PKG|>>> $PKG" teste/quedas.txt; then
  echo "o app fechou por erro durante o teste (quedas.txt)" >> teste/falhou.txt; grep -E -A12 "Process: $PKG|>>> $PKG" teste/quedas.txt | head -40 >> teste/falhou.txt
fi
if grep -q "FATAL EXCEPTION" teste/logcat.txt; then
  grep -A25 "FATAL EXCEPTION" teste/logcat.txt | head -50 >> teste/falhou.txt
fi
pkill -f "http.server 8099" || true   # servidor da lista de teste: se ficar vivo, o passo do emulador não termina
exit 0
