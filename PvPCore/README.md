# PvPCore

Competitive Minecraft Java PvP server plugin project (environment preparation stage).

- **Target platform:** Paper 1.21.11 / Java 21
- **Build:** Gradle 9.9.4 via wrapper, `io.papermc.paperweight.userdev` 2.0.0-beta.24 (Mojang-mapped production artifact, no Spigot reobfuscation)
- **Approved blueprint:** see `docs/` (10 planning documents, copied unchanged from the planning stage)
- **Status:** environment and build skeleton only. No gameplay logic, commands, listeners, matchmaking, ELO, arenas or kits are implemented yet.

## Structure

```
PvPCore/
├── .devcontainer/devcontainer.json
├── docs/                    # 10 approved planning documents
├── src/main/java/           # empty (Stage 3+)
├── src/main/resources/      # empty (Stage 3+)
├── src/test/java/           # empty (Stage 3+)
├── gradle/wrapper/
├── build.gradle
├── settings.gradle
├── gradle.properties
├── .gitignore
└── README.md
```

A root `.devcontainer/devcontainer.json` is also provided so GitHub Codespaces auto-detects the Linux Java 21 environment and opens `PvPCore/` as the workspace folder.

## Local / Codespace setup

Requires JDK 21.

```bash
cd PvPCore
./gradlew --version
./gradlew clean build
```

On Windows PowerShell: `.\gradlew.bat clean build`.

The first build downloads the Paper 1.21.11 dev bundle and can take several minutes; subsequent builds use the Gradle cache.

## Git and authentication

- Existing repository: `https://github.com/arshad001khan/mincraft.git` (branch `main`).
- `online-mode=true` only; never commit tokens, credentials, server jars, or world data.
- To authenticate securely for pushing, use GitHub CLI (`gh auth login`) with browser/device flow under the `arshad001khan` account, or Git Credential Manager (`git credential-manager github login`) with that account. Never paste tokens into chat or commit them.

## Codespaces limitations

Development/testing only: 30-minute default idle shutdown, 12-hour maximum session, 120 core-hours/month on GitHub Free (60 h on a 2-core machine), ephemeral storage, and private-by-default port forwarding. Raw Minecraft TCP reachability through forwarded ports must be verified; `gh codespace ssh -- -L 25565:localhost:25565` is the safe local playtest option. Sustainable 24/7 hosting is a separate self-managed VPS + Docker Compose deployment described in `docs/DEPLOYMENT_PLAN.md`.
