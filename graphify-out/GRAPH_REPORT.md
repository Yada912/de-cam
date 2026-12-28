# Graph Report - editor  (2026-12-29)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 2387 nodes · 6645 edges · 119 communities (70 shown, 49 thin omitted)
- Extraction: 96% EXTRACTED · 4% INFERRED · 0% AMBIGUOUS · INFERRED: 251 edges (avg confidence: 0.86)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `6f82806e`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- SoundConfig
- .close
- IntBounds
- ColorTest.kt
- HudConfigRepository
- SettingsScreen.kt
- VisionPipeline.kt
- RenderEngine
- AudioCapture.kt
- DeCamSystem
- ModesTest.kt
- VideoRecorder
- Components.kt
- ZslRing
- PartnerCamera
- CameraModel
- MediaStoreOutput
- Research
- EditorPanels.kt
- Panorama.kt
- EglCore
- Dim
- CameraScreen.kt
- Tab
- Controls.kt
- Feature
- framestats.cpp
- .takePhoto
- ProControls.kt
- ThermalLevel
- VideoEditor.kt
- LongExposureLook
- Product.kt
- photo.cpp
- pano.cpp
- DeCamSystem.kt
- Viewfinder
- EditorTest
- FrameRect
- RenderSettings
- Develop
- RawPicture
- JpegTags
- Tool
- FN
- PhotoStyle
- README.md
- EditorModel
- Theme.kt
- Pano
- Sources.kt
- EditorTest.kt
- EditorPicture.kt
- SoundControls
- MonitorKind
- CaptureBudget
- Stroke
- SoundRecorder
- Test
- RenderEngine.kt
- CubeLut
- FlashControl
- PhotoEditor.kt
- CameraTest.kt
- Decisions
- RELEASE_NOTES.md
- .draw
- MainActivity.kt
- User guide
- de-cam
- EditTest.kt
- .assertEquals
- PhotoEditor
- ScanAndProductTest.kt
- engine/FocusTest.kt
- Status
- CameraEngine.kt
- CameraEngine
- EditorModel.kt
- EditStage.kt
- SourceAnswer
- Detection
- GlProgram
- .drawCamera
- .fromRing
- HudConfig
- PictureView
- .classify
- ModePanel
- CameraCaptureSession
- RecorderTest
- FN
- graph.py
- EditStore
- LookupResult
- Guide for AI agents
- FlatCurve
- ExposureControl
- Spectrum
- LensOption
- VisionThrottle
- Pcm
- DualConfig
- SoundTest
- Contributing
- D33 Our own reader for raw files
- D8 Separate budgets for barcodes and text

## God Nodes (most connected - your core abstractions)
1. `Recipe` - 84 edges
2. `CameraModel` - 82 edges
3. `DeCamSystem` - 80 edges
4. `EditorModel` - 77 edges
5. `CameraEngine` - 63 edges
6. `RenderEngine` - 47 edges
7. `Dim` - 42 edges
8. `CubeLut` - 42 edges
9. `CameraCaps` - 41 edges
10. `PhotoEditor` - 41 edges

## Surprising Connections (you probably didn't know these)
- `D5 Shutter angles that respect mains light` --references--> `ExposureMath`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/exposure/Exposure.kt
- `Architecture` --references--> `SoundChain`  [INFERRED]
  docs/ARCHITECTURE.md → core/src/main/kotlin/io/github/yada912/decam/core/audio/SoundChain.kt
- `D4 Flat profile in the camera's own tone curve` --references--> `FlatCurve`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/color/CubeLut.kt
- `D8 Separate budgets for barcodes and text` --references--> `VisionThrottle`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/scan/ScanStabilizer.kt
- `Architecture` --references--> `VideoRecorder`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/record/VideoRecorder.kt

## Import Cycles
- None detected.

## Communities (119 total, 49 thin omitted)

### Community 0 - "SoundConfig"
Cohesion: 0.27
Nodes (3): Biquad, SoundChain, SoundConfig

### Community 1 - ".close"
Cohesion: 0.15
Nodes (4): StateCallback, StateCallback, Failed, Running

### Community 2 - "IntBounds"
Cohesion: 0.12
Nodes (15): ControlPanel(), Angle, ExposureLimit, FRAME_DURATION, SENSOR_MAX_EXPOSURE, SENSOR_MAX_ISO, SENSOR_MIN_EXPOSURE, SENSOR_MIN_ISO (+7 more)

### Community 3 - "ColorTest.kt"
Cohesion: 0.14
Nodes (6): Matrix3, RgbGains, SensorColorCalibration, WhiteBalance, WhiteBalanceAnchor, ColorTest

### Community 4 - "HudConfigRepository"
Cohesion: 0.20
Nodes (3): HudConfigRepository, ConfigValidation, HudConfigCodec

### Community 5 - "SettingsScreen.kt"
Cohesion: 0.14
Nodes (9): Pill(), Audit(), Choice(), JsonEditor(), Many(), name(), Section(), SettingsScreen() (+1 more)

### Community 7 - "RenderEngine"
Cohesion: 0.21
Nodes (4): Analysis, Encoder, RenderEngine, Target

### Community 8 - "AudioCapture.kt"
Cohesion: 0.10
Nodes (3): AudioCapture, AudioInput, bluetooth()

### Community 9 - "DeCamSystem"
Cohesion: 0.17
Nodes (4): DeCamSystem, ProductCard, SavedPhoto, Session

### Community 11 - "VideoRecorder"
Cohesion: 0.11
Nodes (5): RecordingClock, RecordingProgress, Sample, VideoRecorder, Callback

### Community 12 - "Components.kt"
Cohesion: 0.08
Nodes (4): Cell(), HudIcon(), panel(), Ruler()

### Community 13 - "ZslRing"
Cohesion: 0.17
Nodes (6): FrameQuality, FrameSelector, Slot, ZslRing, Frame, ZslRingTest

### Community 14 - "PartnerCamera"
Cohesion: 0.18
Nodes (3): PartnerCamera, StateCallback, StateCallback

### Community 17 - "Research"
Cohesion: 0.10
Nodes (19): D10 Open Food Facts through one request, D14 One stitcher for sweeps and spheres, D16 Sound is processed in one chain, before the split, D17 Two cameras are drawn into one video, D19 The phone finds the faces, the app only follows, D2 One camera stream, fanned out on the GPU, D30 One program for the preview and the saved file, D6 Media3 muxer (+11 more)

### Community 18 - "EditorPanels.kt"
Cohesion: 0.06
Nodes (10): CameraPanel(), Choices(), DialRow(), DialRows(), far(), place(), set(), Slide() (+2 more)

### Community 19 - "Panorama.kt"
Cohesion: 0.06
Nodes (25): GuideStep, Lens, Orientation, PanoramaCanvas, PanoramaGuide, PanoramaHint, DONE, HOLD_LEVEL (+17 more)

### Community 21 - "Dim"
Cohesion: 0.06
Nodes (41): CameraCaps, DeviceReport, Dim, EncoderCaps, Facing, BACK, EXTERNAL, FRONT (+33 more)

### Community 22 - "CameraScreen.kt"
Cohesion: 0.06
Nodes (3): drawFace(), open(), EditorScreen()

### Community 23 - "Tab"
Cohesion: 0.12
Nodes (16): Tab, AUDIO, DUAL, LAPSE, LONG, PANO, PHOTO, SCAN (+8 more)

### Community 24 - "Controls.kt"
Cohesion: 0.11
Nodes (6): Range(), CameraControls, ControlApplier, Kelvin, Preset, WhiteBalanceControl

### Community 25 - "Feature"
Cohesion: 0.09
Nodes (21): Feature, DUAL_CAMERA, FACE_FOCUS, FLASH, FLAT_PROFILE, HEVC_10BIT, LEVEL, LIVE_SCOPES (+13 more)

### Community 26 - "framestats.cpp"
Cohesion: 0.40
Nodes (4): Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(), sharpness()

### Community 28 - "ProControls.kt"
Cohesion: 0.11
Nodes (9): angle(), formatLabel(), LutPanel(), ProDeck(), ProTopBar(), roomLeft(), ScreensPanel(), timerLabel() (+1 more)

### Community 29 - "ThermalLevel"
Cohesion: 0.11
Nodes (16): Bitrates, LoadPolicy, RecordingGuard, StopReason, BACKGROUNDED, LOW_BATTERY, LOW_STORAGE, OVERHEATING (+8 more)

### Community 30 - "VideoEditor.kt"
Cohesion: 0.06
Nodes (9): Section, VideoEdit, viewOf(), Film, Scene, Sound, VideoEditor, VideoExport (+1 more)

### Community 31 - "LongExposureLook"
Cohesion: 0.15
Nodes (9): LongExposureLook, NIGHT, SMOOTH, TRAILS, LongExposurePlan, LongExposures, FrameTap, LongExposure (+1 more)

### Community 32 - "Product.kt"
Cohesion: 0.13
Nodes (4): CachedProduct, Product, ProductCache, SqliteProductCache

### Community 33 - "photo.cpp"
Cohesion: 0.13
Nodes (8): gainFor(), Stack, brightest, frames, height, maxima, sums, width

### Community 34 - "pano.cpp"
Cohesion: 0.14
Nodes (19): Fit, bias, error, gain, used, w, Grey, h (+11 more)

### Community 36 - "Viewfinder"
Cohesion: 0.15
Nodes (12): Aids(), BottomBar(), CameraScreen(), drawCrop(), drawGuides(), FocusLock(), Shutter(), SmallScreens() (+4 more)

### Community 44 - "FrameRect"
Cohesion: 0.16
Nodes (4): FaceFollower, FrameGeometry, FrameRect, FocusTest

### Community 45 - "RenderSettings"
Cohesion: 0.06
Nodes (10): MonitorLayout, MonitorScreen, CaptureProcessingTest, GpuPipelineTest, Bench, NativePano, NativePhoto, NativeStack (+2 more)

### Community 46 - "Develop"
Cohesion: 0.11
Nodes (10): Develop, Grading, LightMap, Shot, SmoothCurve, Zone, ALL, HIGHLIGHTS (+2 more)

### Community 47 - "RawPicture"
Cohesion: 0.13
Nodes (5): Directory, Entry, RawException, RawPicture, ShadingMap

### Community 49 - "Tool"
Cohesion: 0.06
Nodes (32): Mixer, Band, AQUA, BLUE, GREEN, MAGENTA, ORANGE, PURPLE (+24 more)

### Community 50 - "FN"
Cohesion: 0.18
Nodes (4): blend(), FN(), shrink(), inBands()

### Community 51 - "PhotoStyle"
Cohesion: 0.11
Nodes (3): PhotoStyle, PhotoEdit, PhotoProcessor

### Community 52 - "README.md"
Cohesion: 0.18
Nodes (4): 0.1 (27 December 2026), Changelog, Not released, First test on a phone

### Community 54 - "Theme.kt"
Cohesion: 0.14
Nodes (3): Know the project, DeCamTheme(), Hud

### Community 55 - "Pano"
Cohesion: 0.11
Nodes (19): Frame, data, f, h, stride, w, Pano, canvas (+11 more)

### Community 56 - "Sources.kt"
Cohesion: 0.11
Nodes (5): Upright, DngSource, JpegSource, PhotoSource, Pixels

### Community 57 - "EditorTest.kt"
Cohesion: 0.10
Nodes (3): VideoCodec, H264, HEVC

### Community 58 - "EditorPicture.kt"
Cohesion: 0.22
Nodes (6): cropGrab(), drawHandles(), editorGestures(), grab(), Places, tap()

### Community 59 - "SoundControls"
Cohesion: 0.35
Nodes (8): Equalizer(), hertz(), label(), SoundControls(), SoundMeters(), SoundPanel(), SoundScreen(), Steps()

### Community 60 - "MonitorKind"
Cohesion: 0.13
Nodes (11): MonitorKind, CLIPPING, FALSE_COLOR, FOCUS_MAP, HISTOGRAM, PARADE, PEAKING, VECTORSCOPE (+3 more)

### Community 62 - "Stroke"
Cohesion: 0.16
Nodes (10): MaskPainter, Channel, ALL, BLUE, GREEN, RED, Mask, Point (+2 more)

### Community 63 - "SoundRecorder"
Cohesion: 0.14
Nodes (7): Architecture, Rules that must hold, Threads, Aac, SoundRecorder, Wav, Writer

### Community 67 - "FlashControl"
Cohesion: 0.40
Nodes (5): FlashControl, AUTO, OFF, ON, TORCH

### Community 70 - "CameraTest.kt"
Cohesion: 0.17
Nodes (9): CameraTest, CameraState, Closed, Opening, AudioMode, AAC, NONE, PCM (+1 more)

### Community 71 - "Decisions"
Cohesion: 0.11
Nodes (20): D11 Pro is a denser Snap, D12 PolyForm Noncommercial 1.0.0, D13 Long exposures are added up from many frames, D15 The lens is measured, not believed, D18 Time left starts from the set bitrate, D1 Camera2 directly, not CameraX, D20 A focus area is taken back with a full-size one of no weight, D21 Downloads are signed with a public test key (+12 more)

### Community 73 - ".draw"
Cohesion: 0.12
Nodes (6): Editor, Canvas, Developer, View, DevelopKey, DevelopShader

### Community 75 - "User guide"
Cohesion: 0.20
Nodes (9): Editing, Focus, Install, Make it yours, Modes, Pro monitoring, Sound, The basics (+1 more)

### Community 76 - "de-cam"
Cohesion: 0.25
Nodes (8): Build, de-cam, Improve it, Install, Licence, Privacy, What it does, Where things are

### Community 77 - "EditTest.kt"
Cohesion: 0.16
Nodes (3): ChannelLevel, LevelMeter, Limiter

### Community 78 - ".assertEquals"
Cohesion: 0.12
Nodes (5): EditGeometry, PixelRect, Crop, Recipe, EditTest

### Community 79 - "PhotoEditor"
Cohesion: 0.16
Nodes (5): Loaded, Closeup, PhotoEditor, Scene, Side

### Community 80 - "ScanAndProductTest.kt"
Cohesion: 0.26
Nodes (5): ProductRepository, ProductSource, RateLimiter, MemoryCache, ScanAndProductTest

### Community 82 - "Status"
Cohesion: 0.40
Nodes (5): Known limits, Not built, Not proven, Proven on the emulator, Status

### Community 85 - "EditorModel.kt"
Cohesion: 0.12
Nodes (5): History, MaskKind, BRUSH, LINEAR, RADIAL

### Community 87 - "SourceAnswer"
Cohesion: 0.20
Nodes (6): Failed, Hit, Miss, OpenFactsParser, SourceAnswer, OpenFactsSource

### Community 88 - "Detection"
Cohesion: 0.23
Nodes (9): Detection, DetectionKind, OTHER_CODE, PRODUCT_BARCODE, QR, TEXT, NormRect, ScanStabilizer (+1 more)

### Community 91 - ".drawCamera"
Cohesion: 0.22
Nodes (3): Input, ShaderKey, Shaders

### Community 94 - "HudConfig"
Cohesion: 0.42
Nodes (11): BehaviorConfig, CaptureConfig, FocusConfig, GeometryConfig, HudConfig, LayoutConfig, MonitoringConfig, StorageConfig (+3 more)

### Community 95 - "PictureView"
Cohesion: 0.40
Nodes (5): PictureView, CLIPPING, FALSE_COLOR, FOCUS_MAP, NORMAL

### Community 96 - ".classify"
Cohesion: 0.35
Nodes (6): Gtin, GtinResult, Invalid, Product, Publication, StoreInternal

### Community 97 - "ModePanel"
Cohesion: 0.33
Nodes (7): Fine(), LongPanel(), ModePanel(), Note(), Options(), PanoramaProgress(), StylePanel()

### Community 103 - "LookupResult"
Cohesion: 0.39
Nodes (4): Found, LookupResult, Unavailable, Unknown

### Community 104 - "Guide for AI agents"
Cohesion: 0.25
Nodes (8): A change is done when, Commands, Good next tasks, Guide for AI agents, Releasing, when the owner asks for it, Rules, Things that cost time before, Work in this loop

### Community 106 - "ExposureControl"
Cohesion: 0.25
Nodes (8): Auto, Continuous, Exact, ExposureControl, FocusControl, Held, Manual, Point

### Community 114 - "Contributing"
Cohesion: 0.50
Nodes (4): Changing the code, Contributing, Licence of your work, The most useful help: a real phone

## Knowledge Gaps
- **232 isolated node(s):** `Unknown`, `Continuous`, `Exact`, `Held`, `Point` (+227 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 535 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **49 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `DeCamSystem` connect `DeCamSystem` to `VisionPipeline.kt`, `RenderEngine`, `AudioCapture.kt`, `ModesTest.kt`, `CameraModel`, `MediaStoreOutput`, `Panorama.kt`, `Dim`, `CameraScreen.kt`, `Feature`, `.takePhoto`, `LongExposureLook`, `Product.kt`, `DeCamSystem.kt`, `FrameRect`, `Theme.kt`, `CaptureBudget`, `SoundRecorder`, `CameraTest.kt`, `EditTest.kt`, `ScanAndProductTest.kt`, `engine/FocusTest.kt`, `CameraEngine`, `SourceAnswer`, `Detection`, `LensOption`?**
  _High betweenness centrality (0.078) - this node is a cross-community bridge._
- **Why does `RenderEngine` connect `RenderEngine` to `RenderEngine.kt`, `CubeLut`, `DeCamSystem.kt`, `DeCamSystem`, `RenderSettings`, `MonitorKind`, `CameraEngine.kt`, `CameraEngine`, `Panorama.kt`, `Dim`, `EglCore`, `GlProgram`, `.drawCamera`, `LongExposureLook`, `SoundRecorder`?**
  _High betweenness centrality (0.073) - this node is a cross-community bridge._
- **Why does `CubeLut` connect `CubeLut` to `RenderEngine.kt`, `ColorTest.kt`, `DeCamSystem.kt`, `PhotoEditor.kt`, `RenderEngine`, `DeCamSystem`, `.draw`, `EditTest.kt`, `Develop`, `CameraModel`, `PhotoEditor`, `PhotoStyle`, `EditorModel.kt`, `CameraScreen.kt`, `EditorTest.kt`, `VideoEditor.kt`?**
  _High betweenness centrality (0.068) - this node is a cross-community bridge._
- **Are the 3 inferred relationships involving `DeCamSystem` (e.g. with `Know the project` and `Architecture`) actually correct?**
  _`DeCamSystem` has 3 INFERRED edges - model-reasoned connections that need verification._
- **Are the 3 inferred relationships involving `CameraEngine` (e.g. with `Threads` and `D1 Camera2 directly, not CameraX`) actually correct?**
  _`CameraEngine` has 3 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Unknown`, `Continuous`, `Exact` to the rest of the system?**
  _232 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `.close` be split into smaller, more focused modules?**
  _Cohesion score 0.14624505928853754 - nodes in this community are weakly interconnected._