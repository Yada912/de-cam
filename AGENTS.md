# Working in de-cam

Read `graphify-out/GRAPH_REPORT.md` or run `graphify query "<question>"` before searching files. Run
`py -3 scripts/graph.py` after changing code or notes. It keeps the links between research and decisions,
which a plain `graphify update .` would drop.

- `core`: pure Kotlin, no Android imports. Test with `./gradlew :core:test`.
- `engine`: Android. `DeCamSystem` is the only class the UI should need.
- `app`: skeleton UI. Colours, sizes and radii come from `Hud`, never from literals.

## Before you call something done
- Test the release build too. R8 has already broken ML Kit once while debug worked (`engine/consumer-rules.pro`).
- Check pixels and not tags. A video with a valid rotation tag was still upside down.
- Say if it ran on the emulator or a phone. Update `docs/STATUS.md`.

## Rules
- Read `docs/ARCHITECTURE.md` ("Rules that must hold") and `docs/DECISIONS.md` before changing the engine.
- A missing phone feature is shown with its reason, never hidden or faked.
- Licence: PolyForm Noncommercial 1.0.0. Do not add GPL code, which cannot be combined with it.

## Windows
- Outside Android Studio, Gradle can fail with "Unable to establish loopback connection". Set
  `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=<a short folder path>` first.
