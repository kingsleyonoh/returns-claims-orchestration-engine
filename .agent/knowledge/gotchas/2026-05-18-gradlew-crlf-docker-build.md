# Gradle Wrapper CRLF in Linux Docker Builds

- **Symptom:** `docker compose build app` fails inside an Alpine Linux build image with `/bin/sh: ./gradlew: not found` or `./gradlew: line 2: \r: not found` even though `gradlew` was copied into the Docker build context.
- **Cause:** The wrapper script has Windows CRLF line endings in the worktree. Linux shell images interpret the carriage returns as part of commands or the shebang path.
- **Solution:** Normalize `gradlew` inside the Docker build stage before invoking it: `RUN sed -i 's/\r$//' gradlew && sh ./gradlew clean bootJar --no-daemon`.
- **Discovered in:** Returns & Claims Orchestration Engine, batch 003, 2026-05-18.
- **Affects:** Docker builds on Linux/Alpine builders from Windows-created worktrees or worktrees that preserve CRLF shell scripts.
