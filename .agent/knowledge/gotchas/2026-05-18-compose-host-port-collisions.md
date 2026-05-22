# Docker Compose Host Port Collisions

- **Symptom:** `docker compose up -d postgres redis` fails with `Bind for 0.0.0.0:5432 failed: port is already allocated` even though the Compose service definitions are otherwise valid.
- **Cause:** Developer machines and YOLO runners may already have PostgreSQL or Redis bound to their conventional host ports. Binding local containers directly to `5432:5432` and `6379:6379` makes the stack fragile.
- **Solution:** Keep container ports standard inside the Compose network (`postgres:5432`, `redis:6379`) but make host ports configurable. This project defaults to `POSTGRES_PORT=15432` and `REDIS_PORT=16379`, with overrides available through gitignored `.env.local` or shell environment variables.
- **Discovered in:** Returns & Claims Orchestration Engine, batch 003, 2026-05-18.
- **Affects:** Docker Compose local development on machines with existing PostgreSQL/Redis services or another project already using the default host ports.
