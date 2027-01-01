# Reference Projects Analysis

This folder contains a codebase-grounded analysis of **Negarit AI** (`app/`) and the four Android reference projects under `reference-projects/`:

| Document | Subject |
| --- | --- |
| [main-app-analysis.md](main-app-analysis.md) | Negarit AI: architecture, UI, permissions, services, AI/voice pipeline, gaps |
| [freedive-analysis.md](freedive-analysis.md) | Freedive (LarryWg/freedive) |
| [tara-analysis.md](tara-analysis.md) | Tara (akhileshchandaluri/Tara) |
| [trb-flow-analysis.md](trb-flow-analysis.md) | TRB Flow (hackoilll000/TRB-FLOW) |
| [freefall-analysis.md](freefall-analysis.md) | Freefall (colonelpanic8/freefall) |
| [RECOMMENDATIONS.md](RECOMMENDATIONS.md) | Cross-project comparison and concrete recommendations for Negarit AI |

## Method

- Source files were read directly from `app/src/main`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, and each project under `reference-projects/`.
- Only source files and documents are stored in `reference-projects/`. Binaries, model weights, images, videos, and build outputs were removed before commit. Statements about bundled models come from build scripts, docs, and source references, not from inspecting the weights.
- Line counts and file names describe the repository at the time of this analysis (branch based on `main` at `a889447`).
- Each reference project has its own license and terms. Treat these documents as technical study, not legal advice. Do not copy third-party code into Negarit AI without checking its license.
