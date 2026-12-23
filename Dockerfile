# Dockerfile raiz — só para deploy pelo Console Web do Cloud Run
# (o console usa a raiz do repo como contexto de build).
# Para builds locais/CLI, continue usando server/Dockerfile a partir de server/.
FROM python:3.12-slim

# ffmpeg (yt-dlp) + curl/unzip (instalação do Deno)
RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg ca-certificates curl unzip \
    && rm -rf /var/lib/apt/lists/*

# Deno = runtime JS do yt-dlp para resolver nsig/EJS (mesmo caminho da referência)
RUN curl -fsSL https://deno.land/install.sh -o /tmp/deno-install.sh \
    && DENO_INSTALL=/usr/local sh /tmp/deno-install.sh -y \
    && rm /tmp/deno-install.sh \
    && deno --version

WORKDIR /srv
COPY server/requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY server/main.py .
EXPOSE 8080
CMD ["sh", "-c", "uvicorn main:app --host 0.0.0.0 --port ${PORT:-8080}"]
