# Groovix music-api (substituto do Node, mesmo contrato)

Backend no estilo do Muka (`api.ddsiiwid.com`): o celular pede,
o **servidor** resolve o YouTube com yt-dlp atualizado e devolve
a URL direta do `googlevideo.com`. O app Android já fala com ele
sem nenhuma mudança (`GET /api/search`, `GET /api/audio`).

## Rodar local

```bash
cd server
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
uvicorn main:app --host 0.0.0.0 --port 8080
# teste:
curl "http://localhost:8080/api/search?q=brasil" | head -c 400
curl "http://localhost:8080/api/audio?url=https://www.youtube.com/watch?v=dQw4w9WgXcQ" | head -c 400
```

## Config remota + telemetria (estilo Muka)

Endpoints novos que deixam o app mudar de estratégia **sem recompilar**:

```bash
# (A) flags de estratégia — app busca no start e em "Salvar e testar"
curl http://localhost:8080/config
# {"version":1,"ytFailLimit":3,"validateStream":true,"telemetry":true,
#  "playerClientOrders":[["android","web","ios"], ...]}

# (B) telemetria — app relata quando uma faixa falhou
curl -X POST http://localhost:8080/api/fail -H 'Content-Type: application/json' \
  -d '{"track":"Shape of You","artist":"Ed Sheeran","source":"youtube",
       "stage":"resolve","reason":"nenhuma fonte resolveu a stream"}'
# leitura (mais recente primeiro):
curl "http://localhost:8080/api/fail/recent?n=20"
```

No `/api/audio` acontecem mais duas coisas:

- **(C) validação de stream:** antes de devolver, o servidor pede 1 byte
  (`Range: bytes=0-0`); status 200/206 = viva, 403/404 = morta e ele tenta o
  próximo cliente (nunca enfileira URL que o player vai estourar).
- **(D) rotação de cliente:** as ordens de `player_client` vêm da config
  (`playerClientOrders`) e são tentadas em cascata.

Pra mudar sem reiniciar, crie `server/config.json` ao lado do `main.py`
(leitura automática por mtime; arquivo ausente/quebrado = defaults):

```json
{
  "ytFailLimit": 7,
  "validateStream": true,
  "telemetry": true,
  "playerClientOrders": [["tv", "web", "android"], ["android", "web", "ios"]]
}
```

Relatos ficam em `server/logs/failures.jsonl` (uma linha JSON por ocorrência).

## Erros de IP / bot check ("Sign in to confirm you're not a bot")

O extrator agora usa as mesmas opções do `playlist-converter` para o `yt-dlp`:

- **Runtime JS automático:** usa `deno` se existir; senão `node`. O Dockerfile
  do Groovix já instala o **Deno** (runtime usado pela referência). Também liga
  o componente EJS (`ejs:github`), necessário para resolver `nsig`/desafios.
- **PO Token (BotGuard):** o plugin `bgutil-ytdlp-pot-provider` é o cliente;
  o servidor que gera os tokens roda em container separado
  (`brainicism/bgutil-ytdlp-pot-provider`, porta 4416) e é apontado por
  `YOUTUBE_POT_PROVIDER_URL`.
- **Cookies:** `YOUTUBE_COOKIES=/caminho/cookies.txt` (ou um arquivo
  `cookies.txt` ao lado do `main.py`). Também aceita
  `YOUTUBE_COOKIES_FROM_BROWSER=chrome` em execução local.
- **Proxy(s):** `YOUTUBE_PROXIES` com vários proxies separados por vírgula/linha
  (tenta em cascata; para cada proxy, percorre todas as ordens de
  `player_client`) ou `YOUTUBE_PROXY` (um só). Só o tráfego do YouTube usa o proxy.

`GET /health` mostra o que está ativo:

```json
{"ok":true,"extractor":{"jsRuntime":"deno","potProvider":true,"cookies":false,"cookiesFromBrowser":false,"proxies":1}}
```

Exemplo:

```bash
export YOUTUBE_PROXIES="http://user:pass@ip1:port,http://user:pass@ip2:port"
export YOUTUBE_COOKIES=/opt/groovix-api/cookies.txt
export YOUTUBE_POT_PROVIDER_URL=http://bgutil-provider:4416
uvicorn main:app --host 0.0.0.0 --port 8099
```

> Cookies dão acesso à conta que os exportou — guarde o arquivo com permissão
> restrita e nunca commite. Exporte em formato Netscape (`cookies.txt`).
>
> Mesmo com Deno + PO Token, alguns IPs de VPS/datacenter continuam recebendo
> "Sign in to confirm you're not a bot" em vídeos populares. Nesse caso o
> caminho é cookies (`YOUTUBE_COOKIES`) ou proxy residencial (`YOUTUBE_PROXIES`).

> **Dica para o app:** se o IP do celular também estiver levando bot check com
> frequência, coloque `"ytFailLimit": 1` no `server/config.json` (ou edite a
> config remota): depois de uma falha no player nativo, o app vai direto para
> este backend em vez de tentar três vezes.

## Deploy na VPS `juuh` + Cloudflare Tunnel

A VPS `juuh` (`163.176.125.53`, alias SSH `juuh`) hospeda o FastAPI em Docker e
o túnel Cloudflare:

- **URL pública:** `https://groovix.mlluizdevtech.com.br`
- **Container:** `/opt/groovix-api`, nome `groovix-api`, `127.0.0.1:8099`
- **Túnel:** `cloudflared-manager@groovix.service`
- **Ingress:** `/home/ubuntu/.cloudflared/groovix.yml` → `http://127.0.0.1:8099`
- **DNS:** CNAME `groovix.mlluizdevtech.com.br` → tunnel `groovix`

```bash
# atualizar o backend a partir da sua máquina
rsync -avz --exclude '.venv' --exclude '__pycache__' --exclude 'logs' \
  --exclude 'config.json' --exclude 'cookies.txt' server/ juuh:/opt/groovix-api/

# na VPS
ssh juuh
cd /opt/groovix-api
docker network create groovix-net 2>/dev/null || true

# provider de PO Token (BotGuard) — na primeira vez/ se ainda não existir
docker rm -f bgutil-provider 2>/dev/null || true
docker run -d --name bgutil-provider --network groovix-net \
  --restart unless-stopped --init \
  brainicism/bgutil-ytdlp-pot-provider:latest

docker build -t groovix-api:latest .
docker rm -f groovix-api || true
mkdir -p logs
docker run -d --name groovix-api --network groovix-net --restart unless-stopped \
  -p 127.0.0.1:8099:8080 \
  -e YOUTUBE_POT_PROVIDER_URL=http://bgutil-provider:4416 \
  -v /opt/groovix-api/logs:/srv/logs \
  groovix-api:latest
```

- **Config remota:** crie `/opt/groovix-api/config.json` e acrescente
  `-v /opt/groovix-api/config.json:/srv/config.json:ro` ao `docker run`
  (hot-reload, sem reiniciar).
- **Telemetria:** `/opt/groovix-api/logs/failures.jsonl`.
- **Cookies/proxy:** passe no `docker run`:
  `-e YOUTUBE_COOKIES=/srv/cookies.txt -v /opt/groovix-api/cookies.txt:/srv/cookies.txt`
  e/ou `-e YOUTUBE_PROXIES="http://..."`.
  Não use `:ro` no `cookies.txt`: o `yt-dlp` regrava o arquivo ao final da
  extração. Para atualizar os cookies, sobrescreva o arquivo e recrie o container
  (um bind mount de arquivo pode manter o inode antigo).
- **PO Token:** `YOUTUBE_POT_PROVIDER_URL=http://bgutil-provider:4416` (provider
  na rede `groovix-net`; `GET /health` mostra `extractor.potProvider`).
- **Logs do container:** `docker logs --tail 50 groovix-api`.

## Docker

```bash
cd server
docker build -t groovix-api .
docker run --rm -p 8080:8080 groovix-api
```

## Publicar (produção)

O app aponta para `https://groovix.mlluizdevtech.com.br`.

### Se der erro Cloudflare 1033 ou 502

Na `juuh`:

```bash
ssh juuh
systemctl status cloudflared-manager@groovix --no-pager
curl http://127.0.0.1:8099/health
docker logs --tail 50 groovix-api
docker restart groovix-api
```

1033 = o Cloudflare não alcança o túnel/origem. Confira se o serviço
`cloudflared-manager@groovix` está ativo e se o CNAME
`groovix.mlluizdevtech.com.br` aponta para o tunnel `groovix`.

Verificação, de qualquer lugar:

```bash
curl https://groovix.mlluizdevtech.com.br/health   # deve responder {"ok":true,...}
```

> **O app agora tem Configurações → Servidor (Backend):** dá pra trocar
> a URL do backend por lá, com botão "Salvar e testar" (chama `/health`)
> — sem reinstalar o APK.

Teste rápido desta máquina (sem Docker):

```bash
cd server
python3 -m venv --without-pip .venv && curl -sSL https://bootstrap.pypa.io/get-pip.py | .venv/bin/python
.venv/bin/pip install -r requirements.txt
.venv/bin/uvicorn main:app --host 0.0.0.0 --port 8099
# app: http://<IP_DA_MAQUINA>:8099 em Configurações -> Servidor
```

### Opção A — nuvem grátis, PC desligado

O `requirements.txt` inclui o cliente do provedor de **PO Token**. Em Cloud Run
é preciso subir o container `brainicism/bgutil-ytdlp-pot-provider` como sidecar
(ou apontar `YOUTUBE_POT_PROVIDER_URL` para um provider externo) — sem ele o
plugin não gera os tokens.

**Google Cloud Run (R$0 dentro do free tier, 2M req/mês):**

```bash
cd server
gcloud auth login
gcloud config set project SEU_PROJECT_ID
gcloud run deploy groovix-api \
  --source . \
  --region southamerica-east1 \
  --allow-unauthenticated \
  --memory 1Gi \
  --timeout 60
# URL sai no final: https://groovix-api-xxxxx-sa.a.run.app
```

Troque o `BASE_URL` no app por essa URL (terminando com `/`),
gere o APK e pronto. Se der `502 no stream`, adicione proxy:

```bash
gcloud run services update groovix-api \
  --region southamerica-east1 \
  --update-env-vars YOUTUBE_PROXY="http://user:pass@host:port"
```

**Render (alternativa, `render.yaml` já incluído):** conecte o
repo e faça deploy automático. Mesma lógica do proxy acima.

### Opção B — VPS barato + proxy residencial (mais estável)

YouTube bloqueia IP de datacenter com mais força. O padrão que
funciona 24/7 sem PC ligado:

1. VPS de ~$5 (Hetzner, Oracle Free, etc.) com este server via Docker
2. Proxy **residencial** barato (~$5/mês, ex. WebShare/NSocks) e:
   ```bash
   docker run -e YOUTUBE_PROXY="http://user:pass@host:port" -p 8080:8080 groovix-api
   ```
   Só o tráfego do YouTube passa pelo proxy; o resto é direto.

### Opção C — casa, mas sem o PC principal

Troque o PC por algo de baixo consumo ligado 24/7:
Raspberry Pi (~5W) ou mini-PC rodando o mesmo Docker + tunnel:

```bash
cloudflared tunnel --url http://localhost:8080
```

Se mudar de domínio, troque `BASE_URL` em
`app/src/main/java/com/seuapp/music/data/api/RetrofitClient.kt`
(deve terminar com `/`).

## Notas

- yt-dlp quebra quando o YouTube muda o player: `pip install -U yt-dlp`
  e restart. O Muka resolve isso com dex/JS hotfix (`api.ddsiiwid.com`);
  aqui basta atualizar o pacote.
- Se der `502 no stream`, o IP do servidor foi bloqueado: rode o
  server na sua casa (IP residencial) em vez de VPS/datacenter.
- **Cold start (Render free / Cloud Run):** a 1ª busca do dia pode
  demorar até 1 min e o app mostra "servidor acordando — busque de
  novo". O app tenta 2x sozinho (timeout 60s) e nunca crasha.
  Pra evitar acordar: crie um monitor grátis no UptimeRobot
  (intervalo 5 min) apontando pra `https://SEU-SERVER/health` —
  mantém o container aquecido de graça.
