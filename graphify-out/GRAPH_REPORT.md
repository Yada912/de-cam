# Graph Report - de-cam  (2026-12-31)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 2914 nodes · 8351 edges · 134 communities (93 shown, 41 thin omitted)
- Extraction: 96% EXTRACTED · 4% INFERRED · 0% AMBIGUOUS · INFERRED: 371 edges (avg confidence: 0.86)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `121465ef`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- SoundConfig
- CameraEngine
- AutoLook
- CubeLut
- CaptureTest.kt
- SettingsScreen.kt
- RenderSettings
- .drawCamera
- SoundRecorder
- PhotoEditor
- ModesTest.kt
- VisionPipeline.kt
- CameraScreen.kt
- ZslRing
- PartnerCamera
- CameraModel
- MediaStoreOutput
- Research
- WhiteBalance
- Quat
- EglCore
- Dim
- ProControls.kt
- Tab
- Controls.kt
- Feature
- framestats.cpp
- LensOption
- .assertEquals
- AudioCapture.kt
- IntBounds
- GalleryScreen.kt
- dispatchers
- photo.cpp
- pano.cpp
- DeCamSystem.kt
- Dial
- Bench
- FrameRect
- Sources.kt
- CaptureTest
- EditorTest.kt
- JpegTags
- RenderEngine
- FN
- LibraryItem
- CONTRIBUTING.md
- VideoSpec
- Theme.kt
- Pano
- CaptureProcessingTest
- ScanAndProductTest.kt
- engine/FocusTest.kt
- EditorPanels.kt
- Copies
- CaptureBudget
- SourceAnswer
- VideoRecorder
- LevelMeter
- MeterReader
- GallerySheets.kt
- LibraryStore
- PanoramaCapture
- LookupResult
- .classify
- Decisions
- RELEASE_NOTES.md
- SoundPanel.kt
- RecorderTest.kt
- User guide
- de-cam
- Kept
- Panorama.kt
- DriveAccess.kt
- EditorTest
- Link
- README.md
- Developer.kt
- CameraEngine.kt
- Components.kt
- D1 Camera2 directly, not CameraX
- DriveUpload
- ScopeRenderer
- EditorModel
- CameraCaps
- EditTest.kt
- DualConfig
- .convert
- ViewerScreen.kt
- VideoEditor
- graph.py
- .draw
- StreamRole
- Places
- ThermalLevel
- VideoEdit
- DeCamSystem
- GalleryModel.kt
- Develop
- RawPicture
- Band
- LibraryTest
- Tool
- Guide for AI agents
- .choose
- .decode
- NativeFrameStats
- LongExposureLook
- EditStage
- MainActivity.kt
- FlatCurve
- Projection
- ExposureLimit
- ZslMode
- FocusControl
- FlashControl
- Mark
- PictureView
- CameraModel.kt
- Frame
- Status

## God Nodes (most connected - your core abstractions)
1. `DeCamSystem` - 91 edges
2. `Recipe` - 85 edges
3. `CameraModel` - 83 edges
4. `EditorModel` - 76 edges
5. `CameraEngine` - 67 edges
6. `RenderEngine` - 50 edges
7. `CubeLut` - 43 edges
8. `Dim` - 42 edges
9. `PhotoEditor` - 42 edges
10. `Pill()` - 42 edges

## Surprising Connections (you probably didn't know these)
- `D23 The automatic mode corrects the phone, it does not replace it` --references--> `AutoPilot`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/auto/AutoPilot.kt
- `D5 Shutter angles that respect mains light` --references--> `ExposureMath`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/exposure/Exposure.kt
- `Architecture` --references--> `SoundChain`  [INFERRED]
  docs/ARCHITECTURE.md → core/src/main/kotlin/io/github/yada912/decam/core/audio/SoundChain.kt
- `Threads` --references--> `CameraEngine`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `D1 Camera2 directly, not CameraX` --references--> `CameraEngine`  [INFERRED]
  docs/DECISIONS.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt

## Import Cycles
- None detected.

## Communities (134 total, 41 thin omitted)

### Community 0 - "SoundConfig"
Cohesion: 0.10
Nodes (8): Biquad, Limiter, Pcm, SoundChain, SoundConfig, Spectrum, SpectrumFrame, SoundTest

### Community 1 - "CameraEngine"
Cohesion: 0.10
Nodes (6): CameraEngine, StateCallback, CaptureException, Failed, Measuring, Photo

### Community 2 - "AutoLook"
Cohesion: 0.09
Nodes (17): AutoLook, AutoPilot, AutoState, Scene, BACKLIGHT, CLOSE_UP, MOTION, NIGHT (+9 more)

### Community 4 - "CaptureTest.kt"
Cohesion: 0.09
Nodes (20): HudConfigRepository, LongExposures, AutoConfig, BehaviorConfig, CaptureConfig, ConfigValidation, FocusConfig, GeometryConfig (+12 more)

### Community 5 - "SettingsScreen.kt"
Cohesion: 0.16
Nodes (13): AlbumName(), CopyFolder(), Drive(), SavingSettings(), Audit(), Choice(), JsonEditor(), Many() (+5 more)

### Community 7 - ".drawCamera"
Cohesion: 0.33
Nodes (3): Input, ShaderKey, Shaders

### Community 8 - "SoundRecorder"
Cohesion: 0.19
Nodes (4): Aac, SoundRecorder, Wav, Writer

### Community 9 - "PhotoEditor"
Cohesion: 0.10
Nodes (6): Loaded, Closeup, PhotoEditor, PhotoInfo, Scene, Side

### Community 11 - "VisionPipeline.kt"
Cohesion: 0.05
Nodes (15): Detection, DetectionKind, OTHER_CODE, PRODUCT_BARCODE, QR, TEXT, NormRect, ScanStabilizer (+7 more)

### Community 12 - "CameraScreen.kt"
Cohesion: 0.05
Nodes (11): OldSurface, PaneTest, CameraScreen(), drawFace(), FocusLock(), SmallScreens(), Viewfinder(), Callback (+3 more)

### Community 13 - "ZslRing"
Cohesion: 0.17
Nodes (6): FrameQuality, FrameSelector, Slot, ZslRing, Frame, ZslRingTest

### Community 14 - "PartnerCamera"
Cohesion: 0.20
Nodes (3): PartnerCamera, StateCallback, StateCallback

### Community 17 - "Research"
Cohesion: 0.09
Nodes (21): D10 Open Food Facts through one request, D16 Sound is processed in one chain, before the split, D17 Two cameras are drawn into one video, D19 The phone finds the faces, the app only follows, D2 One camera stream, fanned out on the GPU, D30 One program for the preview and the saved file, D33 Our own reader for raw files, D6 Media3 muxer (+13 more)

### Community 18 - "WhiteBalance"
Cohesion: 0.12
Nodes (6): Matrix3, RgbGains, SensorColorCalibration, WhiteBalance, WhiteBalanceAnchor, ColorTest

### Community 19 - "Quat"
Cohesion: 0.12
Nodes (5): Quat, step(), View, FrameTap, MotionTracker

### Community 21 - "Dim"
Cohesion: 0.08
Nodes (20): DeviceReport, Dim, EncoderCaps, Facing, BACK, EXTERNAL, FRONT, GpuCaps (+12 more)

### Community 22 - "ProControls.kt"
Cohesion: 0.14
Nodes (10): angle(), ControlPanel(), formatLabel(), LutPanel(), ProDeck(), ProTopBar(), roomLeft(), ScreensPanel() (+2 more)

### Community 23 - "Tab"
Cohesion: 0.12
Nodes (16): Tab, AUDIO, DUAL, LAPSE, LONG, PANO, PHOTO, SCAN (+8 more)

### Community 24 - "Controls.kt"
Cohesion: 0.12
Nodes (6): Auto, CameraControls, ControlApplier, Kelvin, Preset, WhiteBalanceControl

### Community 25 - "Feature"
Cohesion: 0.09
Nodes (21): Feature, DUAL_CAMERA, FACE_FOCUS, FLASH, FLAT_PROFILE, HEVC_10BIT, LEVEL, LIVE_SCOPES (+13 more)

### Community 26 - "framestats.cpp"
Cohesion: 0.23
Nodes (4): Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(), sharpness()

### Community 28 - ".assertEquals"
Cohesion: 0.13
Nodes (5): Mixer, EditGeometry, Crop, Recipe, EditTest

### Community 29 - "AudioCapture.kt"
Cohesion: 0.08
Nodes (5): ChannelLevel, Architecture, Threads, AudioCapture, bluetooth()

### Community 30 - "IntBounds"
Cohesion: 0.15
Nodes (8): Angle, ExposureMath, IntBounds, LongBounds, SensorExposure, Shutter, Speed, ExposureTest

### Community 31 - "GalleryScreen.kt"
Cohesion: 0.10
Nodes (26): Pill(), Actions, Cell(), ChosenBar(), ColorButton(), Field(), Filters(), GalleryScreen() (+18 more)

### Community 32 - "dispatchers"
Cohesion: 0.20
Nodes (4): CachedProduct, Product, ProductCache, SqliteProductCache

### Community 33 - "photo.cpp"
Cohesion: 0.09
Nodes (14): boxMean(), clearBlock(), FN(), gainFor(), lookUp(), lumaOf(), smooth(), Stack (+6 more)

### Community 34 - "pano.cpp"
Cohesion: 0.14
Nodes (23): blend(), Fit, bias, error, gain, used, w, Grey (+15 more)

### Community 35 - "DeCamSystem.kt"
Cohesion: 0.09
Nodes (3): Faces, PanoramaState, ProductCard

### Community 36 - "Dial"
Cohesion: 0.10
Nodes (14): Dial, Dials, DialUnit, DEGREES, MIRED, PERCENT, PIXELS, STOPS (+6 more)

### Community 44 - "FrameRect"
Cohesion: 0.17
Nodes (4): FaceFollower, FrameGeometry, FrameRect, FocusTest

### Community 45 - "Sources.kt"
Cohesion: 0.09
Nodes (6): PixelRect, Upright, DngSource, JpegSource, PhotoSource, Pixels

### Community 46 - "CaptureTest"
Cohesion: 0.19
Nodes (3): Lens, PanoramaGuide, CaptureTest

### Community 48 - "JpegTags"
Cohesion: 0.07
Nodes (13): JpegTags, ExportFormat, JPEG, ORIGINAL, PNG, WEBP, ExportSpec, SphereCrop (+5 more)

### Community 49 - "RenderEngine"
Cohesion: 0.16
Nodes (5): Analysis, Encoder, RenderEngine, RenderStats, Target

### Community 50 - "FN"
Cohesion: 0.16
Nodes (3): FN(), shrink(), inBands()

### Community 51 - "LibraryItem"
Cohesion: 0.12
Nodes (11): byDay(), Day, Entry, Photo, LibraryItem, decode(), load(), MediaLibrary (+3 more)

### Community 52 - "CONTRIBUTING.md"
Cohesion: 0.29
Nodes (5): Changing the code, Contributing, Licence of your work, The most useful help: a real phone, First test on a phone

### Community 53 - "VideoSpec"
Cohesion: 0.21
Nodes (5): CameraTest, CameraState, Closed, Opening, VideoSpec

### Community 54 - "Theme.kt"
Cohesion: 0.09
Nodes (10): Know the project, DeCamTheme(), Hud, MarkColor, BLUE, GREEN, ORANGE, PURPLE (+2 more)

### Community 55 - "Pano"
Cohesion: 0.12
Nodes (17): Pano, bitmap, canvas, cosines, drift, felt, focalScale, frames (+9 more)

### Community 56 - "CaptureProcessingTest"
Cohesion: 0.13
Nodes (3): CaptureProcessingTest, NativePano, NativePhoto

### Community 57 - "ScanAndProductTest.kt"
Cohesion: 0.26
Nodes (5): ProductRepository, ProductSource, RateLimiter, MemoryCache, ScanAndProductTest

### Community 59 - "EditorPanels.kt"
Cohesion: 0.07
Nodes (10): far(), place(), set(), Fine(), LongPanel(), ModePanel(), Note(), Options() (+2 more)

### Community 60 - "Copies"
Cohesion: 0.11
Nodes (5): Gallery and saving, Copies, CopyJob, CopySettings, CopyState

### Community 62 - "SourceAnswer"
Cohesion: 0.20
Nodes (6): Failed, Hit, Miss, OpenFactsParser, SourceAnswer, OpenFactsSource

### Community 63 - "VideoRecorder"
Cohesion: 0.13
Nodes (5): Take, RecordingProgress, Sample, VideoRecorder, Callback

### Community 64 - "LevelMeter"
Cohesion: 0.14
Nodes (3): LevelMeter, RecordingClock, MediaAndConfigTest

### Community 68 - "PanoramaCapture"
Cohesion: 0.24
Nodes (3): FinishedPanorama, Held, PanoramaCapture

### Community 69 - "LookupResult"
Cohesion: 0.39
Nodes (4): Found, LookupResult, Unavailable, Unknown

### Community 70 - ".classify"
Cohesion: 0.35
Nodes (6): Gtin, GtinResult, Invalid, Product, Publication, StoreInternal

### Community 71 - "Decisions"
Cohesion: 0.08
Nodes (29): D11 Pro is a denser Snap, D12 PolyForm Noncommercial 1.0.0, D13 Long exposures are added up from many frames, D14 One stitcher for sweeps and spheres, D15 The lens is measured, not believed, D18 Time left starts from the set bitrate, D20 A focus area is taken back with a full-size one of no weight, D21 Downloads are signed with a public test key (+21 more)

### Community 72 - "RELEASE_NOTES.md"
Cohesion: 0.50
Nodes (3): Help by testing, Install, New in 0.2.1

### Community 73 - "SoundPanel.kt"
Cohesion: 0.41
Nodes (9): Equalizer(), hertz(), label(), SoundControls(), SoundMeters(), SoundPanel(), SoundScreen(), Steps() (+1 more)

### Community 74 - "RecorderTest.kt"
Cohesion: 0.15
Nodes (9): VideoCodec, H264, HEVC, RecorderTest, Track, AudioMode, AAC, NONE (+1 more)

### Community 75 - "User guide"
Cohesion: 0.17
Nodes (12): Automatic mode, Editing, Focus, Gallery, Install, Make it yours, Modes, Pro monitoring (+4 more)

### Community 76 - "de-cam"
Cohesion: 0.25
Nodes (8): Build, de-cam, Improve it, Install, Licence, Privacy, What it does, Where things are

### Community 77 - "Kept"
Cohesion: 0.22
Nodes (9): Kept, focal, gain, h, quality, r, sensor, small (+1 more)

### Community 78 - "Panorama.kt"
Cohesion: 0.09
Nodes (13): GuideStep, Orientation, PanoramaHint, DONE, HOLD_LEVEL, READY, SLOWER, TURN (+5 more)

### Community 79 - "DriveAccess.kt"
Cohesion: 0.15
Nodes (5): Ask, DriveAccess, DriveAnswer, Problem, Ready

### Community 81 - "Link"
Cohesion: 0.25
Nodes (8): Link, a, b, felt, light, shown, turn, weight

### Community 82 - "README.md"
Cohesion: 0.22
Nodes (7): 0.1 (27 December 2026), 0.2.1 (31 December 2026), 0.2 (29 December 2026), Changelog, Before many people use it, Steps, Turning on Google Drive

### Community 84 - "Developer.kt"
Cohesion: 0.16
Nodes (3): View, GlException, GlProgram

### Community 85 - "CameraEngine.kt"
Cohesion: 0.08
Nodes (5): CaptureCallback, StateCallback, CaptureCallback, Running, Telemetry

### Community 86 - "Components.kt"
Cohesion: 0.09
Nodes (6): Cell(), HudIcon(), Pane(), panel(), Ruler(), Rules that must hold

### Community 87 - "D1 Camera2 directly, not CameraX"
Cohesion: 0.40
Nodes (5): D1 Camera2 directly, not CameraX, D3 Photo buffer in four levels, D4 Flat profile in the camera's own tone curve, R1 The likely test phone, R3 CameraX

### Community 90 - "DriveUpload"
Cohesion: 0.22
Nodes (7): Answer, Done, DriveException, DriveUpload, Gone, Next, Part

### Community 93 - "CameraCaps"
Cohesion: 0.39
Nodes (3): CameraCaps, FeatureResolver, FeatureState

### Community 94 - "EditTest.kt"
Cohesion: 0.13
Nodes (15): MaskPainter, Channel, ALL, BLUE, GREEN, RED, Mask, MaskKind (+7 more)

### Community 97 - "ViewerScreen.kt"
Cohesion: 0.08
Nodes (5): describe(), Film(), OpenElsewhere(), Viewer(), ZoomPicture()

### Community 98 - "VideoEditor"
Cohesion: 0.13
Nodes (4): viewOf(), Film, VideoEditor, VideoInfo

### Community 100 - ".draw"
Cohesion: 0.15
Nodes (4): Editor, Developer, DevelopKey, DevelopShader

### Community 101 - "StreamRole"
Cohesion: 0.20
Nodes (9): LensPlanner, PlannedStream, SessionPlan, StreamPlanner, StreamRole, RAW, STILL_JPEG, VIEWFINDER (+1 more)

### Community 102 - "Places"
Cohesion: 0.38
Nodes (6): cropGrab(), drawHandles(), editorGestures(), grab(), Places, tap()

### Community 103 - "ThermalLevel"
Cohesion: 0.13
Nodes (15): LoadPolicy, RecordingGuard, StopReason, BACKGROUNDED, LOW_BATTERY, LOW_STORAGE, OVERHEATING, ThermalLevel (+7 more)

### Community 105 - "DeCamSystem"
Cohesion: 0.14
Nodes (7): Exact, ExposureControl, PhotoEdit, DeCamSystem, RecordingState, SavedPhoto, Session

### Community 106 - "GalleryModel.kt"
Cohesion: 0.12
Nodes (5): open(), Access, ALL, CHOSEN, OWN

### Community 107 - "Develop"
Cohesion: 0.14
Nodes (5): Develop, Grading, LightMap, Shot, SmoothCurve

### Community 108 - "RawPicture"
Cohesion: 0.13
Nodes (5): Directory, Entry, RawException, RawPicture, ShadingMap

### Community 109 - "Band"
Cohesion: 0.22
Nodes (9): Band, AQUA, BLUE, GREEN, MAGENTA, ORANGE, PURPLE, RED (+1 more)

### Community 112 - "Tool"
Cohesion: 0.15
Nodes (13): Tool, CAMERA, COLOR, CROP, CURVE, DETAIL, EFFECTS, GRADE (+5 more)

### Community 113 - "Guide for AI agents"
Cohesion: 0.18
Nodes (8): A change is done when, Commands, Good next tasks, Guide for AI agents, Releasing, when the owner asks for it, Rules, Things that cost time before, Work in this loop

### Community 114 - ".choose"
Cohesion: 0.30
Nodes (7): CameraPanel(), Choices(), DialRow(), DialRows(), Slide(), ToolPanel(), Typed()

### Community 118 - "LongExposureLook"
Cohesion: 0.15
Nodes (8): LongExposureLook, NIGHT, SMOOTH, TRAILS, LongExposurePlan, LongExposure, LongExposureState, NativeStack

### Community 123 - "ExposureLimit"
Cohesion: 0.33
Nodes (6): ExposureLimit, FRAME_DURATION, SENSOR_MAX_EXPOSURE, SENSOR_MAX_ISO, SENSOR_MIN_EXPOSURE, SENSOR_MIN_ISO

### Community 124 - "ZslMode"
Cohesion: 0.22
Nodes (9): Availability, AVAILABLE, DEGRADED, UNAVAILABLE, ZslMode, FAST_CAPTURE, HAL_MANAGED, PRIVATE_REPROCESS (+1 more)

### Community 125 - "FocusControl"
Cohesion: 0.40
Nodes (5): Continuous, FocusControl, Held, Manual, Point

### Community 126 - "FlashControl"
Cohesion: 0.40
Nodes (5): FlashControl, AUTO, OFF, ON, TORCH

### Community 127 - "Mark"
Cohesion: 0.20
Nodes (6): Kind, ALL, PHOTOS, VIDEOS, Library, Mark

### Community 128 - "PictureView"
Cohesion: 0.40
Nodes (5): PictureView, CLIPPING, FALSE_COLOR, FOCUS_MAP, NORMAL

### Community 131 - "CameraModel.kt"
Cohesion: 0.11
Nodes (12): MonitorKind, CLIPPING, FALSE_COLOR, FOCUS_MAP, HISTOGRAM, PARADE, PEAKING, VECTORSCOPE (+4 more)

### Community 135 - "Frame"
Cohesion: 0.33
Nodes (6): Frame, data, f, h, stride, w

### Community 136 - "Status"
Cohesion: 0.40
Nodes (5): Known limits, Not built, Not proven, Proven on the emulator, Status

## Knowledge Gaps
- **293 isolated node(s):** `Exact`, `Entry`, `Continuous`, `Held`, `Point` (+288 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 641 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **41 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `CameraEngine` connect `CameraEngine` to `DeCamSystem.kt`, `StreamRole`, `DeCamSystem`, `FrameRect`, `ZslRing`, `PartnerCamera`, `RenderEngine`, `AudioCapture.kt`, `WhiteBalance`, `CameraEngine.kt`, `VideoSpec`, `D1 Camera2 directly, not CameraX`, `Controls.kt`, `LensOption`, `CameraCaps`, `IntBounds`?**
  _High betweenness centrality (0.060) - this node is a cross-community bridge._
- **Why does `DeCamSystem` connect `DeCamSystem` to `CameraEngine`, `AutoLook`, `CameraModel.kt`, `CubeLut`, `ModesTest.kt`, `VisionPipeline.kt`, `CameraModel`, `MediaStoreOutput`, `Quat`, `Dim`, `Feature`, `LensOption`, `AudioCapture.kt`, `dispatchers`, `DeCamSystem.kt`, `FrameRect`, `CaptureTest`, `RenderEngine`, `VideoSpec`, `Theme.kt`, `ScanAndProductTest.kt`, `engine/FocusTest.kt`, `CaptureBudget`, `SourceAnswer`, `VideoRecorder`, `CameraCaps`, `LongExposureLook`?**
  _High betweenness centrality (0.052) - this node is a cross-community bridge._
- **Why does `RenderEngine` connect `RenderEngine` to `CameraEngine`, `AutoLook`, `CubeLut`, `CameraModel.kt`, `RenderSettings`, `.drawCamera`, `Quat`, `EglCore`, `Dim`, `AudioCapture.kt`, `DeCamSystem.kt`, `Bench`, `MeterReader`, `Panorama.kt`, `VideoEditor.kt`, `Developer.kt`, `CameraEngine.kt`, `ScopeRenderer`, `DeCamSystem`, `LongExposureLook`?**
  _High betweenness centrality (0.041) - this node is a cross-community bridge._
- **Are the 5 inferred relationships involving `DeCamSystem` (e.g. with `Know the project` and `Architecture`) actually correct?**
  _`DeCamSystem` has 5 INFERRED edges - model-reasoned connections that need verification._
- **Are the 3 inferred relationships involving `CameraEngine` (e.g. with `Threads` and `D1 Camera2 directly, not CameraX`) actually correct?**
  _`CameraEngine` has 3 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Exact`, `Entry`, `Continuous` to the rest of the system?**
  _293 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `SoundConfig` be split into smaller, more focused modules?**
  _Cohesion score 0.09872241579558652 - nodes in this community are weakly interconnected._