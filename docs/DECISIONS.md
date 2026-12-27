# Decisions

Each entry says what was chosen, why, and what would change it.

## D1 Camera2 directly, not CameraX
The brief suggests CameraX with Camera2 interop. `CameraEngine` needs its own stream plan, its own
photo buffer and per-frame manual control, and CameraX wants to own all three. Its photo buffer also
turns off during video. Cost: phone quirks that CameraX works around are now ours to find.
Change it if real phones turn out to need many such fixes.

## D2 One camera stream, fanned out on the GPU
`StreamPlanner` asks for a viewfinder stream and a photo stream, then adds a buffer or RAW only if the
phone accepts it, and drops back step by step. Preview, video and scanner share one stream.

## D3 Photo buffer in four levels
`ZslMode`: reprocessed private frames, a YUV ring, the phone's own buffer, then an ordinary fast
capture. The app picks the best one the phone supports and always knows which one it used.
`FrameSelector` chooses by time, sharpness, focus and movement.

## D4 Flat profile in the camera's own tone curve
A log curve applied in a shader comes after the phone has already cut the picture to 8 bits, so it
only stretches what is left. `FlatCurve` is sent as `TONEMAP_CURVE`, before that cut, with a matching
LUT for viewing. Phones without a custom tone curve do not get a fake version.

## D5 Shutter angles that respect mains light
180° at 24 fps flickers under 50 Hz light. 172.8° does not. `ExposureMath` works these out for 50
and 60 Hz, and the ruler offers them. 50 Hz is the default, as in Indonesia.

## D6 Media3 muxer
`VideoRecorder` uses Media3's `Mp4Muxer`, which rewrites the file index about once a second. A killed
app loses about a second. Android's own muxer writes the index at the end and can lose the whole take.

## D7 HEVC only with a hardware encoder
Software HEVC fell seconds behind at 1080p in testing. H.264 is the fallback. Stopping waits while
frames still arrive, and does not use a fixed limit, which used to cut off the end.

## D8 Separate budgets for barcodes and text
Reading text costs many times more than reading a barcode. When both shared one budget, text was so
slow that its result expired before it could be confirmed. `VisionThrottle` now has one for each.

## D9 SQLite and HttpURLConnection, no Room or Ktor
One table and one GET request do not justify two libraries and a code generator.

## D10 Open Food Facts through one request
`product_type=all` makes the service redirect to its beauty, pet or general sister site. One request
covers all of them. The app allows itself 12 a minute, below the limit of 15, and remembers misses for a day.

## D11 Pro is a denser Snap
Both modes use the same controls. Switching changes the chrome only and never restarts the camera.
Changing between photo and video does restart it, because the picture shape changes.

## D12 PolyForm Noncommercial 1.0.0
Chosen by the owner, and the same as card-scanner. The source is open, and commercial use needs permission.

## D13 Long exposures are added up from many frames
Phone sensors stop at a fraction of a second to about 30 s. Adding frames has no such limit, shows
progress, and can be stopped early. The cost is small gaps between frames, which the app shows as a share.

## D14 One stitcher for sweeps and spheres
Every frame lands on one equirectangular canvas. The gyroscope aims, the picture corrects.

## D15 The lens is measured, not believed
The emulator reports a lens about half as long as the real one, which doubled every edge. The first
turn is compared with the gyroscope to find the true focal length. A plain wall leaves the reported one.

## D16 Sound is processed in one chain, before the split
Audio tab and video share gain, cuts, hum filter, equaliser and limiter. Clipping is judged on the raw
input, because a limiter hides it. The microphone changes without a restart. Its source type cannot.

## D17 Two cameras are drawn into one video
One file, one encoder, and the layout can change while recording. Phones that do not promise two
cameras are still tried, and fall back to one with a message.

## D18 Time left starts from the set bitrate
It moves to the measured rate over a minute and never assumes less than a third of the set rate. A quiet
start used to promise a day.

## D19 The phone finds the faces, the app only follows
Camera2 reports faces from the image processor with every frame, so there is no extra picture to copy
and no model to run. `FaceFollower` picks one, ignores trembling and speaks to the camera at most five
times a second. ML Kit could find faces on phones without this, but it would add size, heat and delay.

## D20 A focus area is taken back with a full-size one of no weight
The emulator camera keeps the last area when none is sent, or when an empty one is sent. Without this,
focus stayed where a face or a tap had been.

## D21 Downloads are signed with a public test key
Android only updates an app when both versions have the same signature. A key made anew for each build would
force people to uninstall first, and a private key needs the owner to store a secret. So the test key is in the
repository, and the download has its own app id, `io.github.yada912.decam.preview`. Anyone can sign with that
key, so only the project's own release page can be trusted. A private key belongs to `io.github.yada912.decam`,
before the app goes to a store. The two can be installed side by side.
