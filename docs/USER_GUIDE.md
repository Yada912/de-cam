# User guide

For the version after 0.1. A greyed-out button means that your phone or lens cannot do it. Tap it to see why.

## Install

[Download de-cam.apk](https://github.com/Yada912/de-cam/releases/latest/download/de-cam.apk) on your phone, open it, and allow the
camera and microphone. A newer version installs over the old one and keeps your settings.

## The basics

- **Snap and Pro:** the button at the bottom right switches between them. Snap keeps it simple. Pro adds manual control and monitoring.
- **Modes:** the strip under the shutter. Settings, "Modes" chooses which ones are shown.
- **Hide everything:** double-tap the picture. Double-tap again to bring the buttons back.
- **Quick video:** in Photo, hold the shutter button to record and let go to stop.
- **Photos or time left:** at the top. It already leaves out the space you keep free under Settings, "Storage".

Photos are saved in `DCIM/de-cam` and videos in `Movies/de-cam`. Sound goes to `Recordings/de-cam`, or to
`Music/de-cam` before Android 12.

## Automatic mode

Snap starts with **Auto** on. It works like the automatic mode of a camera: it looks at the scene and sets
brightness, colour and shutter by itself. The button shows what it found: Portrait, Backlight, Night, Motion, Text or
Close-up. Tap it to turn it off, and only the phone's own automatic is left. Pro starts without it.

**Clear text** makes writing in your photos and scans easier to read, and leaves the rest of the picture alone. It is
off until you tap it. It cannot bring back letters that are too blurred to read.

## Focus

| You do | It does |
| --- | --- |
| Nothing | Focuses by itself. It stays on the largest face if the lens can find faces |
| Tap a face | Stays on that face |
| Tap anywhere else | Focuses there for 5 seconds. Settings, "Focus" changes the time |
| Press and hold | Locks focus and brightness there, until you tap "Focus locked" |
| Pro, Focus | Whole picture, faces, or a distance by hand |

## Modes

| Mode | How to use it |
| --- | --- |
| Photo | "Style" opens the looks. Move the dot on the grid for tone and colour, and set how strong it is. "Save look" keeps yours |
| Video | Pro sets size, codec, frame rate, shutter angle and LUT |
| Scan | Point at a barcode, QR code or text, then tap the result |
| Audio | Sound only. See below |
| Dual | Both cameras in one video, in a corner or split. The switch button swaps them, also while recording |
| Pano | Press the shutter, then turn slowly to either side. Photos are taken by themselves. It ends at the angle you chose, or when you press again |
| 360 | Press the shutter, then turn on the spot and follow the arrow. Photos are taken by themselves, and more of them the slower you turn. Dots show what is missing. It ends when everything is covered, or when you press again. Then wait a moment while it is joined |
| Long | Choose a time or type one, such as `45s`, `2m` or `1h 30m`, up to 12 hours. Use a tripod. "Trails" keeps lights as lines and "Night" gathers more light |
| Lapse | A time-lapse, 5 to 900 times faster. Settings has every speed in between |
| Slo-mo | Half speed, from 60 frames a second |

## Pro monitoring

"Screens" chooses the small live pictures. Tap one to enlarge it and again to shrink it.

- **Peaking** colours sharp edges, and **In focus** maps sharpness from blue to red.
- **Clipping** marks what is lost to pure white or black. **Zebra** stripes a range of brightness you set.
- **False colour** shows exposure as colours.
- **Histogram**, **waveform**, **RGB parade** and **vectorscope** measure brightness and colour.

These are never saved in your photos or videos. A LUT is saved only when it says "Recorded".

## Sound

The Audio tab and the sound panel in video share the same controls: microphone, gain, equaliser, low and high
cut, hum filter and limiter. A wired, USB or Bluetooth microphone appears in the list when it is connected.
Bluetooth microphones only have call quality on most phones. Time-lapse and slow motion are silent.

## Make it yours

Settings changes colours, sizes, buttons and modes. The same settings can be edited, exported and imported as
JSON at the bottom. A mistake there is explained and never replaces what works.
