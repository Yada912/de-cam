# Architecture

One camera stream goes to the GPU, and the GPU makes every other picture from it. Adding a monitor
or a scanner never adds a camera stream, which is what keeps weak phones inside their limits.

```
CameraEngine ── PRIV stream ──> RenderEngine ──> viewfinder (LUT, peaking, zebra, scopes)
     │                               ├─────────> VideoRecorder ──> MP4 (LUT only if baked in)
     │                               ├─────────> VisionPipeline ──> Detection ──> ProductRepository
     │                               ├─────────> MeterReader ──> AutoPilot ──> exposure, colour, shadows
     │                               └─────────> FrameTap ──> LongExposure, PanoramaCapture ──> C++ ──> photo
     └── JPEG / RAW / ZSL ring ──> photo
```

`DeCamSystem` is the one entry point. The UI reads its flows and calls its functions, and holds no camera code.

A second camera (`PartnerCamera`) adds its own stream, and the GPU draws both into one picture.
Sound takes its own way: `AudioCapture` ──> `SoundChain` ──> `VideoRecorder` or `SoundRecorder`.
Faces come with the camera's results, so `FaceFollower` needs no picture at all.

## Editor

```
JPEG or DNG ──> Developer (one shader) ──> screen, histogram, tiles ──> new JPEG
video ──> decoder ──> Developer ──> encoder ──> Mp4Muxer ──> new MP4
                      sound ───────────────────────┘
```

`Recipe` in `core` holds every change as numbers, and `Dials.ALL` lists every number there is. The editor's pages are
drawn from that list, so a new dial needs an entry there and a line in `DevelopShader`. `PhotoEditor` and
`VideoEditor` are the two entry points. They need no camera, and nothing of them exists while the editor is closed.

## Gallery and saving

```
MediaStore ──> MediaLibrary ──> GalleryModel ──> grid, viewer ──> PhotoEditor or Exporter ──> new file
LibraryStore (library.db: colours, labels, notes, copies to make) ──┘
MediaStoreOutput ──> Copies ──> CopyJob ──> chosen folder, Google Drive
```

Every new file passes `MediaStoreOutput`, so the album and the copies hold for the camera, the editor and exports alike.
`CopyJob` runs under Android's `JobScheduler`, also while the app is closed. `Copies` keeps the list on disk, so a restart loses nothing.

## Threads

| Thread | Work |
| --- | --- |
| camera | `CameraEngine`: every Camera2 call and callback |
| GPU | `RenderEngine`: draws viewfinder, encoder and scanner pictures from one frame |
| panorama | `PanoramaCapture`: keeps each photo as a file and joins it roughly. All are joined again at the end |
| `decam-vision` | `VisionPipeline`: hands small grey pictures to ML Kit, at most one at a time |
| `decam-mux` | `VideoRecorder`: encoder output to file |
| `decam-edit`, `decam-film` | The editor's GPU work for photos and for playing video |
| `decam-export` | Writing an edited video |
| `decam-audio` | `AudioCapture`: microphone, gain, meters |

The scanner is asked before each frame whether it is free. If not, that frame is never drawn for it.
So scanning may be late, but it cannot slow the viewfinder.

## Rules that must hold

- Nothing may read a camera or GPU buffer after its reader closes. `VisionPipeline` counts its users, and the last one closes.
- Check a capability before setting a key. `ControlApplier` skips what a lens does not list, because some phones reject the whole request.
- Every missing feature carries a reason from `FeatureResolver`. The UI shows that reason and hides nothing.
- `core` has no Android imports.
- The editor never writes to a photo or video that exists. It only makes new files.
- The preview and the saved file go through the same shader. A shortcut in one of them would make them differ.
- Show a camera or video surface only through `Pane`. On Android 10 and 11 a bare one wipes everything drawn before it.
- A take is finished before the camera closes, whatever ended it: user, heat, storage, battery or a phone call.
