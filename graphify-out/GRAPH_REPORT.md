# Graph Report - de-cam  (2026-12-25)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 1184 nodes · 2752 edges · 45 communities (27 shown, 18 thin omitted)
- Extraction: 98% EXTRACTED · 2% INFERRED · 0% AMBIGUOUS · INFERRED: 50 edges (avg confidence: 0.89)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `8166feb2`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- LevelMeter.kt
- CameraEngine.kt
- Controls.kt
- CubeLut
- HudConfig
- CameraScreen.kt
- VisionPipeline.kt
- RenderEngine
- AudioCapture.kt
- GpuPipelineTest.kt
- CameraTest.kt
- VideoRecorder
- Components.kt
- ZslRing
- CapabilityScanner.kt
- CameraModel
- MediaStoreOutput.kt
- Decisions
- SettingsScreen
- SessionPlan
- EglCore
- CameraCaps
- CameraScreen
- CameraModel.kt
- Feature
- framestats.cpp
- Dim
- Pill
- DeCamSystem.kt
- MainActivity.kt
- MediaAndConfigTest.kt
- ScanAndProductTest.kt
- Facing
- CapabilityTest
- Callback
- Test
- FrameGeometry
- HardwareLevel
- RecordingClock

## God Nodes (most connected - your core abstractions)
1. `CameraEngine` - 51 edges
2. `DeCamSystem` - 51 edges
3. `CameraModel` - 49 edges
4. `RenderEngine` - 38 edges
5. `CameraCaps` - 35 edges
6. `Dim` - 32 edges
7. `VideoRecorder` - 31 edges
8. `Feature` - 26 edges
9. `VisionPipeline` - 24 edges
10. `HudConfig` - 23 edges

## Surprising Connections (you probably didn't know these)
- `D5 Shutter angles that respect mains light` --references--> `ExposureMath`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/exposure/Exposure.kt
- `Threads` --references--> `CameraEngine`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `D1 Camera2 directly, not CameraX` --references--> `CameraEngine`  [INFERRED]
  docs/DECISIONS.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `Threads` --references--> `VideoRecorder`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/record/VideoRecorder.kt
- `D6 Media3 muxer` --references--> `VideoRecorder`  [INFERRED]
  docs/DECISIONS.md → engine/src/main/kotlin/io/github/yada912/decam/engine/record/VideoRecorder.kt

## Import Cycles
- None detected.

## Communities (45 total, 18 thin omitted)

### Community 0 - "LevelMeter.kt"
Cohesion: 0.21
Nodes (3): ChannelLevel, LevelMeter, MicGain

### Community 1 - "CameraEngine.kt"
Cohesion: 0.05
Nodes (13): CameraEngine, CaptureCallback, StateCallback, CaptureCallback, StateCallback, CameraState, CaptureException, Closed (+5 more)

### Community 2 - "Controls.kt"
Cohesion: 0.05
Nodes (31): Angle, ExposureLimit, FRAME_DURATION, SENSOR_MAX_EXPOSURE, SENSOR_MAX_ISO, SENSOR_MIN_EXPOSURE, SENSOR_MIN_ISO, ExposureMath (+23 more)

### Community 3 - "CubeLut"
Cohesion: 0.07
Nodes (9): CubeLut, CubeParseException, FlatCurve, Matrix3, RgbGains, SensorColorCalibration, WhiteBalance, WhiteBalanceAnchor (+1 more)

### Community 4 - "HudConfig"
Cohesion: 0.05
Nodes (18): Before you call something done, Rules, Windows, Working in de-cam, HudConfigRepository, DeCamTheme(), Hud, BehaviorConfig (+10 more)

### Community 6 - "VisionPipeline.kt"
Cohesion: 0.08
Nodes (15): Detection, DetectionKind, OTHER_CODE, PRODUCT_BARCODE, QR, TEXT, NormRect, ScanStabilizer (+7 more)

### Community 7 - "RenderEngine"
Cohesion: 0.07
Nodes (10): GlException, GlProgram, Analysis, Encoder, RenderEngine, RenderStats, Target, ScopeRenderer (+2 more)

### Community 9 - "GpuPipelineTest.kt"
Cohesion: 0.07
Nodes (10): GpuPipelineTest, Bench, Ean13, RenderSettings, ScopeMode, HISTOGRAM, OFF, PARADE (+2 more)

### Community 10 - "CameraTest.kt"
Cohesion: 0.08
Nodes (8): CameraTest, RecorderTest, Track, AudioMode, AAC, NONE, PCM, VideoSpec

### Community 11 - "VideoRecorder"
Cohesion: 0.09
Nodes (4): RecordingProgress, Sample, VideoRecorder, Callback

### Community 13 - "ZslRing"
Cohesion: 0.15
Nodes (6): FrameQuality, FrameSelector, Slot, ZslRing, Frame, ZslRingTest

### Community 15 - "CameraModel"
Cohesion: 0.12
Nodes (4): CameraModel, VideoCodec, H264, HEVC

### Community 17 - "Decisions"
Cohesion: 0.07
Nodes (31): D10 Open Food Facts through one request, D11 Pro is a denser Snap, D12 PolyForm Noncommercial 1.0.0, D1 Camera2 directly, not CameraX, D2 One camera stream, fanned out on the GPU, D3 Photo buffer in four levels, D4 Flat profile in the camera's own tone curve, D5 Shutter angles that respect mains light (+23 more)

### Community 18 - "SettingsScreen"
Cohesion: 0.44
Nodes (7): Audit(), Choice(), JsonEditor(), Range(), Section(), SettingsScreen(), Toggle()

### Community 19 - "SessionPlan"
Cohesion: 0.33
Nodes (7): PlannedStream, SessionPlan, StreamRole, RAW, STILL_JPEG, VIEWFINDER, ZSL_RING

### Community 21 - "CameraCaps"
Cohesion: 0.39
Nodes (3): CameraCaps, FeatureResolver, FeatureState

### Community 22 - "CameraScreen"
Cohesion: 0.36
Nodes (6): BottomBar(), CameraScreen(), Shutter(), SnapTopBar(), Thumbnail(), Viewfinder()

### Community 23 - "CameraModel.kt"
Cohesion: 0.13
Nodes (4): Tab, PHOTO, SCAN, VIDEO

### Community 25 - "Feature"
Cohesion: 0.08
Nodes (24): Availability, AVAILABLE, DEGRADED, UNAVAILABLE, Feature, FLASH, FLAT_PROFILE, HEVC_10BIT (+16 more)

### Community 26 - "framestats.cpp"
Cohesion: 0.27
Nodes (4): Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(), sharpness()

### Community 27 - "Dim"
Cohesion: 0.29
Nodes (8): DeviceReport, Dim, EncoderCaps, GpuCaps, HighSpeedMode, StreamSize, SessionRequest, StreamPlanner

### Community 28 - "Pill"
Cohesion: 0.31
Nodes (11): Cell(), panel(), Pill(), Ruler(), AudioPanel(), ControlPanel(), formatLabel(), LutPanel() (+3 more)

### Community 29 - "DeCamSystem.kt"
Cohesion: 0.05
Nodes (24): LensOption, Bitrates, LoadPolicy, RecordingGuard, StopReason, BACKGROUNDED, LOW_BATTERY, LOW_STORAGE (+16 more)

### Community 32 - "ScanAndProductTest.kt"
Cohesion: 0.05
Nodes (25): CachedProduct, Failed, Found, Hit, LookupResult, Miss, OpenFactsParser, Product (+17 more)

### Community 33 - "Facing"
Cohesion: 0.32
Nodes (5): Facing, BACK, EXTERNAL, FRONT, LensPlanner

### Community 44 - "FrameGeometry"
Cohesion: 0.18
Nodes (3): drawGuides(), FrameGeometry, FrameRect

### Community 48 - "HardwareLevel"
Cohesion: 0.29
Nodes (7): HardwareLevel, EXTERNAL, FULL, LEGACY, LEVEL_3, LIMITED, UNKNOWN

## Knowledge Gaps
- **97 isolated node(s):** `Closed`, `Opening`, `Angle`, `Speed`, `Continuous` (+92 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 309 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **18 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `RenderEngine` connect `RenderEngine` to `CameraEngine.kt`, `CubeLut`, `VisionPipeline.kt`, `GpuPipelineTest.kt`, `EglCore`, `Dim`, `DeCamSystem.kt`?**
  _High betweenness centrality (0.134) - this node is a cross-community bridge._
- **Why does `CameraEngine` connect `CameraEngine.kt` to `Controls.kt`, `CubeLut`, `VisionPipeline.kt`, `RenderEngine`, `ZslRing`, `Decisions`, `SessionPlan`, `CameraCaps`, `DeCamSystem.kt`?**
  _High betweenness centrality (0.127) - this node is a cross-community bridge._
- **Why does `DeCamSystem` connect `DeCamSystem.kt` to `LevelMeter.kt`, `ScanAndProductTest.kt`, `CameraEngine.kt`, `CubeLut`, `HudConfig`, `VisionPipeline.kt`, `RenderEngine`, `AudioCapture.kt`, `CameraTest.kt`, `VideoRecorder`, `FrameGeometry`, `CapabilityScanner.kt`, `CameraModel`, `MediaStoreOutput.kt`, `CameraCaps`, `CameraModel.kt`, `Feature`, `Dim`?**
  _High betweenness centrality (0.125) - this node is a cross-community bridge._
- **Are the 2 inferred relationships involving `CameraEngine` (e.g. with `Threads` and `D1 Camera2 directly, not CameraX`) actually correct?**
  _`CameraEngine` has 2 INFERRED edges - model-reasoned connections that need verification._
- **Are the 2 inferred relationships involving `DeCamSystem` (e.g. with `Working in de-cam` and `Architecture`) actually correct?**
  _`DeCamSystem` has 2 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Closed`, `Opening`, `Angle` to the rest of the system?**
  _97 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `CameraEngine.kt` be split into smaller, more focused modules?**
  _Cohesion score 0.05485232067510549 - nodes in this community are weakly interconnected._