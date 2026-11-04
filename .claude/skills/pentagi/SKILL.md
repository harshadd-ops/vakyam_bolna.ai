---
name: pentagi
description: Install, configure, run, and operate PentAGI (vxcontrol/pentagi) — a self-hosted, open-source multi-agent AI penetration-testing system (Go + React, Docker Compose). Use when the user wants to deploy PentAGI, wire up its LLM providers/env, reach its web UI or GraphQL/REST API, add optional stacks (Langfuse, Graphiti knowledge graph, observability), or troubleshoot its compose setup. For AUTHORIZED security testing only.
---

# PentAGI

Fully autonomous, self-hosted AI-agent system for **authorized** penetration testing.
Repo: https://github.com/vxcontrol/pentagi (MIT). Site/installer: https://pentagi.com.
Stack: Go backend (REST + GraphQL), React/TypeScript frontend, PostgreSQL + pgvector,
optional Neo4j/Graphiti, 20+ security tools (nmap, Metasploit, sqlmap, …) run in
sandboxed Docker containers, plus Langfuse/Grafana observability.

## Authorization first — non-negotiable

PentAGI drives real offensive security tooling. Before helping anyone run it:

- **Only test systems the user owns or is explicitly authorized to assess.** This is the
  project's own rule (see the repo's `EULA.md`) and a hard requirement here.
- Help with **setup, configuration, operation, and troubleshooting** of PentAGI itself,
  and with scoping/running it against authorized targets, labs, CTFs, and owned infra.
- Do **not** help target third-party systems without authorization, evade detection for
  malicious ends, or weaponize results against systems the user has no permission to touch.
- If the target or authorization is unclear, ask before proceeding with anything that
  would actually scan or attack a host.

## Requirements

Docker + Docker Compose (or Podman); ~2 vCPU / 4 GB RAM / 20 GB disk; internet for images.
At least one LLM provider API key (below).

## Install

### Option A — interactive installer (recommended)

```bash
mkdir -p pentagi && cd pentagi
wget -O installer.zip https://pentagi.com/downloads/linux/amd64/installer-latest.zip
unzip installer.zip
./installer          # use sudo ./installer for production
```

(Other OS/arch builds are under `https://pentagi.com/downloads/<os>/<arch>/`.)

### Option B — manual Docker Compose

```bash
mkdir pentagi && cd pentagi
curl -o .env https://raw.githubusercontent.com/vxcontrol/pentagi/master/.env.example
curl -o example.custom.provider.yml https://raw.githubusercontent.com/vxcontrol/pentagi/master/examples/configs/custom-openai.provider.yml
curl -o example.ollama.provider.yml  https://raw.githubusercontent.com/vxcontrol/pentagi/master/examples/configs/ollama-llama318b.provider.yml
curl -o example.bedrock.provider.yml https://raw.githubusercontent.com/vxcontrol/pentagi/master/examples/configs/bedrock.provider.yml
curl -O https://raw.githubusercontent.com/vxcontrol/pentagi/master/docker-compose.yml
docker compose up -d
```

> The three `example.*.provider.yml` files **must exist before `up`** — Docker otherwise
> creates directories in place of the missing mount sources. On Windows, run these under
> Git Bash / WSL, or fetch the files with `curl.exe` from PowerShell.

## Access & first login

- Web UI: `https://localhost:8443`
- Default login: `admin@pentagi.com` / `admin` — **change the password immediately.**
- Swagger: `https://localhost:8443/api/v1/swagger/index.html`
- GraphQL: `/api/v1/graphql` (playground at `/api/v1/graphql/playground`); REST + GraphQL accept Bearer tokens.

## LLM providers (set at least one in `.env`)

| Provider | Key env vars |
|---|---|
| OpenAI | `OPEN_AI_KEY`, `OPEN_AI_SERVER_URL` (default `https://api.openai.com/v1`) |
| Anthropic | `ANTHROPIC_API_KEY`, `ANTHROPIC_SERVER_URL` |
| Gemini | `GEMINI_API_KEY` |
| AWS Bedrock | `BEDROCK_REGION` + one of `BEDROCK_DEFAULT_AUTH=true` / `BEDROCK_BEARER_TOKEN` / `BEDROCK_ACCESS_KEY_ID`+`BEDROCK_SECRET_ACCESS_KEY` |
| Ollama | `OLLAMA_SERVER_URL`, `OLLAMA_SERVER_MODEL` (+ `OLLAMA_SERVER_API_KEY` for Cloud) |
| DeepSeek / GLM / Kimi / Qwen / MiniMax | `DEEPSEEK_API_KEY` / `GLM_API_KEY` / `KIMI_API_KEY` / `QWEN_API_KEY` / `MINIMAX_API_KEY` |
| Mistral / xAI | `MISTRAL_API_KEY` / `XAI_API_KEY` |
| Custom OpenAI-compatible (experimental) | `LLM_SERVER_URL`, `LLM_SERVER_KEY`, `LLM_SERVER_MODEL`, `LLM_SERVER_CONFIG_PATH` |

**Optional search:** `DUCKDUCKGO_ENABLED`, `SPLOITUS_ENABLED`, `GOOGLE_API_KEY`+`GOOGLE_CX_KEY`,
`TAVILY_API_KEY`, `FIRECRAWL_API_KEY`, `TRAVERSAAL_API_KEY`, `PERPLEXITY_API_KEY`, `SEARXNG_URL`.

**Optional knowledge graph (Graphiti/Neo4j):** `GRAPHITI_ENABLED=false` (default),
`GRAPHITI_URL`, `NEO4J_URI`, `NEO4J_USER`, `NEO4J_PASSWORD`.

## Harden before any non-local use

- Change `COOKIE_SIGNING_SALT`, `PENTAGI_POSTGRES_USER`/`PENTAGI_POSTGRES_PASSWORD`,
  `NEO4J_PASSWORD`, and set real `SERVER_SSL_CRT`/`SERVER_SSL_KEY`.
- Services bind `127.0.0.1` by default. To expose: set `PENTAGI_LISTEN_IP=0.0.0.0`,
  `PENTAGI_LISTEN_PORT=8443`, `PUBLIC_URL=https://<server-ip>:8443`, `CORS_ORIGINS`
  (use the real IP, not `0.0.0.0`), recreate containers, then e.g. `sudo ufw allow 8443/tcp`.
- Flow sandboxes publish callback ports `DOCKER_PORTS_BASE` (default `28000`–`29999`) on
  `DOCKER_PUBLIC_IP` — firewall this range.
- **Avoid bind-mounting the host Docker socket (`DOCKER_SOCKET`)**: an agent with it can
  compromise the host. Prefer a hardened dind daemon over TLS; only use `DOCKER_SOCKET` on
  trusted single-node dev. For production, isolate worker execution on separate hardware
  (see the repo's Worker Node Setup guide).

## Optional stacks (order matters)

If `up` fails with a missing `pentagi-network` / `observability-network` / `langfuse-network`,
bring up `docker-compose.yml` first, then as needed:

```bash
docker compose -f docker-compose-langfuse.yml up -d       # Langfuse analytics (ClickHouse/Redis/MinIO)
docker compose -f docker-compose-graphiti.yml up -d       # Neo4j/Graphiti knowledge graph
docker compose -f docker-compose-observability.yml up -d  # Grafana/VictoriaMetrics/Jaeger/Loki
```

## Operate

```bash
docker compose ps                 # status
docker compose logs -f pentagi    # follow backend logs
docker compose pull && docker compose up -d   # upgrade
docker compose down               # stop (add -v to wipe volumes/data)
```

Run a flow from the web UI (New Flow → describe the authorized target/task) or via the
GraphQL/REST API with a Bearer token. Results, commands, and outputs persist in PostgreSQL;
flows export to web view / Markdown / PDF.

## Troubleshooting

- **Provider dir created instead of file** → the `example.*.provider.yml` files weren't present before `up`; create them and recreate.
- **Network-not-found on `up`** → start base compose first, then optional stacks (above).
- **TLS warning in browser** → self-signed cert by default; supply real `SERVER_SSL_*` for real use.
- **No LLM / auth errors** → confirm at least one provider key in `.env` and that containers were recreated after editing it.
