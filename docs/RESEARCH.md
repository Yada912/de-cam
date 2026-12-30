# Research

Checked in December 2026. Items marked *inferred* are my reading and not a stated fact.

## R1 The likely test phone
*Inferred* from card-scanner's notes: Infinix Hot 11S NFC (X6812B), Android 11, Helio G88.
[GSMArena](https://www.gsmarena.com/infinix_hot_11s_nfc-11605.php) and
[others](https://www.gsmchoice.com/en/compare/infinix-hot11snfc/) list a 50 MP main camera and helper
sensors, with no ultrawide and no telephoto. Whether it opens manual control to apps is unknown.
If it is the phone, 0.5x and 5x lenses, 10-bit video and Kelvin from the system are out, and
manual exposure, RAW and 4K are in doubt. Affects D1, D3 and D4.

## R2 Camera2
[Multi-camera](https://developer.android.com/media/camera/camera2/multi-camera) and the
[API reference](https://developer.android.com/reference/android/hardware/camera2) set the rules:
manual control, RAW and reprocessing are each optional, per lens. Affects D2.

## R3 CameraX
[Release notes](https://developer.android.com/jetpack/androidx/releases/camera): 1.7.0 is stable.
Its zero-shutter-lag mode needs private reprocessing and does not work with flash or video. Affects D1.

## R4 Open Food Facts
[API documentation](https://openfoodfacts.github.io/openfoodfacts-server/api/): 15 product reads a
minute per address, and bans for going over. The brief assumed far more room. Tagged with
Indonesia: 9,516 foods, 501 beauty products and 267 other products, so food may be found and most
household goods will not. Affects D10.

## R5 UPCitemdb
[Trial plan](https://www.upcitemdb.com): 100 lookups a day, and it did not know a common Indonesian
water bottle that Open Food Facts did. Not used.

## R6 ML Kit
[Barcodes](https://developers.google.com/ml-kit/vision/barcode-scanning/android) need about two
pixels per bar. [Text](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) is
one model per script, and only Latin is included here. Affects D8.

## R7 Media3 muxer
[FragmentedMp4Muxer](https://developer.android.com/reference/androidx/media3/muxer/FragmentedMp4Muxer)
is the alternative, but fragmented files open in fewer editors. The one-second index update of
`Mp4Muxer` was read in the 1.11.2 source and then confirmed by a test. Affects D6.

## R8 Apple's camera apps
[Photographic Styles](https://support.apple.com/en-is/guide/iphone/iph629d2cd37/ios): a pad for tone and
colour plus a strength slider. [Final Cut Camera](https://support.apple.com/en-nz/120849): peaking, zebra,
false colour, meters and recording time left.

## R9 Photo spheres
[Photo Sphere metadata](https://developers.google.com/streetview/spherical-metadata) tells viewers that a
picture is a sphere. Affects D14.

## R10 Two cameras at once
[Concurrent streaming](https://source.android.com/docs/core/camera/concurrent-streaming): from Android 11 a
phone can list pairs that work. All cameras must be open before any is configured. Affects D17.

## R11 Microphones
[AudioManager](https://developer.android.com/reference/android/media/AudioManager): a Bluetooth microphone
needs the headset's call connection, with call quality. [Raw source](https://developer.android.com/reference/android/media/MediaRecorder.AudioSource)
is only promised by some phones. Affects D16.

## R12 Faces from the camera
[CaptureResult.STATISTICS_FACES](https://developer.android.com/reference/android/hardware/camera2/CaptureResult#STATISTICS_FACES)
gives boxes and scores when the lens lists a face detection mode. Not every lens does. Affects D19.

## R30 Raw files from Android
[DngCreator](https://developer.android.com/reference/android/hardware/camera2/DngCreator) writes uncompressed
16-bit data with the lens shading as an opcode. [The DNG specification](https://helpx.adobe.com/camera-raw/digital-negative.html)
describes both. Affects D33.

## R31 Decoders that fail
[MediaCodec.CodecException](https://developer.android.com/reference/android/media/MediaCodec.CodecException) can
come at any time. On the emulator the fast decoder always fails inside an app, because its own security rules
stop it. The export then starts again with the next decoder. The software decoder there is read by the GPU as if
16 to 235 were 0 to 255, although the file says otherwise, so exports from the emulator look a little paler. Affects D30.

## R32 Surfaces that wipe their surroundings
Android 10 and 11 clear the place of a `SurfaceView` with
[`canvas.drawColor(0, CLEAR)`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android11-release/core/java/android/view/SurfaceView.java),
which has no bounds and relies on the parent to clip. Android 12 clears only the view's own rectangle. Compose does not clip a view that it
hosts, so everything drawn earlier disappears and still takes taps. The emulator here runs Android 17 and never shows it. Affects D36.

## R33 The shared gallery
[Photos from other apps](https://developer.android.com/training/data-storage/shared/media) need a permission, an app's own do not.
Since Android 14 a person can also allow single photos. From Android 11 the system asks before files of others go to the trash.
Android guesses the time zone of a photo without one from the age of the file, in steps of 15 minutes. That was seen on the emulator. Affects D37, D39.

## R34 Google Drive
[AuthorizationClient](https://developer.android.com/identity/authorization) asks for access and hands out a token. Google knows the app by its package
name and signing key, so no id goes into the code. The scope [`drive.file`](https://developers.google.com/workspace/drive/api/guides/api-specific-auth)
covers only files the app made, and counts as not sensitive. [Resumable uploads](https://developers.google.com/workspace/drive/api/guides/manage-uploads)
go on where they stopped. Affects D38.
