# Guide for AI agents

de-cam is an Android camera, version 0.2.1. Its aim is to do a great deal while staying light and fast,
also on cheap phones. This file is all you need to start. `CLAUDE.md` points here.

## Know the project

| Question | Where |
| --- | --- |
| What works, what is unproven, what is missing | `docs/STATUS.md` |
| How the parts fit, and rules that must hold | `docs/ARCHITECTURE.md` |
| Why something is the way it is | `docs/DECISIONS.md` (D1, D2, ...) |
| Facts about Android and services, with sources | `docs/RESEARCH.md` (R1, R2, ...) |
| What the user sees | `docs/USER_GUIDE.md` |
| Which code touches which | `graphify-out/GRAPH_REPORT.md`, or `graphify query "<question>"` |

- `core`: pure Kotlin, no Android imports. Put logic here whenever you can, because it tests in seconds.
- `engine`: Android and C++. `DeCamSystem` is the only class the UI should need.
- `app`: skeleton UI. Colours, sizes and radii come from `Hud`, never from literals.

## Work in this loop

1. **Read** the status, the decisions that touch your task, and the code. Do not undo a decision by accident.
   If one is wrong, say so and write a new one.
2. **Look up** Android behaviour in the official documentation. Phones and API levels differ, and memory is often out of date.
3. **Write a test that fails**, in `core` if the logic can live there.
4. **Change** as little as the task needs. Work on a branch, unless the owner says otherwise.
5. **Check** with the commands below, and look at the saved picture, video or sound itself.
6. **Write down** what changed: `docs/STATUS.md` always, `CHANGELOG.md` when a user would notice,
   `docs/DECISIONS.md` when you chose between real options, `docs/USER_GUIDE.md` when a control changed.
7. **Report honestly**: what ran, where it ran, what failed and what nobody has tried.

## Commands

```
./gradlew :core:test                          # always
./gradlew :app:assembleDebug                  # always
./gradlew :engine:connectedDebugAndroidTest   # after any change in engine, needs an emulator or phone
./gradlew :app:assembleRelease                # after a new library or a change to shrinking rules
python3 scripts/graph.py                      # after changing code or notes. Windows: py -3 scripts/graph.py
```

The graph script needs `pip install graphifyy`. It keeps the links between research and decisions, which a
plain `graphify update .` would drop. If you cannot run it, say so in your report.

One test class: add `-Pandroid.testInstrumentationRunnerArguments.class=io.github.yada912.decam.engine.FocusTest`.

## A change is done when

- The tests pass, and none that matter were skipped. "OK" also appears when every test skipped itself.
- The release build still works if you touched libraries. R8 once broke ML Kit while debug worked (`engine/consumer-rules.pro`).
- You checked pixels and not only tags. A video with a valid rotation tag was still upside down.
- The notes are updated, and say emulator or phone. **Never write that something works on a phone unless it ran on one.**

## Rules

- **Stay light.** No new camera stream, no per-frame copy and no new library without a decision that says what it costs.
  Ask first whether the phone's own hardware or the GPU can do it.
- **Never fake a feature.** What a phone cannot do is greyed out with a reason from `FeatureResolver`.
- **Check before you set.** `ControlApplier` skips camera keys that a lens does not list.
- **Never lose a take.** Whatever stops a recording, the file is finished first.
- **Privacy.** Nothing new leaves the phone without a setting, a line in the README and the owner's yes.
- **Licence.** PolyForm Noncommercial 1.0.0. Do not change it, remove notices, or add GPL code. List new
  third-party parts in `NOTICE`. The licence covers work done with AI in the same way as any other.
- **Leave to the owner:** merging, releases, licence changes, and anything that costs money or cannot be undone.
- **No secrets** or personal data in code, notes, logs or commits.

## Things that cost time before

- The emulator's back camera takes no manual control, finds no faces, and claims a lens about half as long as the real one.
- Only the emulator's front camera has a face detector, and there is no face to see. `FocusTest` plays the detector.
- The emulator offers live scopes only with `-gpu host -feature GuestAngle,GLESDynamicVersion,Vulkan`.
- Two heavy jobs at once make recording tests fail. Run `./gradlew --stop` before you use the app on a small computer.
- On Windows, outside Android Studio, Gradle can fail with "Unable to establish loopback connection". Set
  `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=<a short folder path>` first.

## Releasing, when the owner asks for it

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, and add the version to `CHANGELOG.md` and `docs/RELEASE_NOTES.md`.
2. Install `./gradlew :app:assemblePreview` on an emulator or phone and use it. This is the exact build people download.
3. Push `main`, then a tag with the same version, such as `v0.3`. `.github/workflows/release.yml` builds and publishes it.
4. Download the published file and install it over the last version.

## Good next tasks

1. Fix what the first real phone shows. `docs/PHONE_TEST.md` is the list to try.
2. Fill gaps under "Not built" in `docs/STATUS.md`, such as following something that is not a face.
3. Make the app smaller. Most of its size is ML Kit for several processor types.
4. A layout for a phone held sideways.
