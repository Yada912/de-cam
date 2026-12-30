# User guide

For version 0.2.1. A greyed-out button means that your phone or lens cannot do it. Tap it to see why.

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
`Music/de-cam` before Android 12. [Saving](#saving) says how to change that.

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

## Editing

The editor opens after each photo. Settings, "Photos" switches that off. In the gallery, "Edit"
opens any photo or video, and closing the editor brings you back there.

| You do | It does |
| --- | --- |
| Drag sideways on the picture | Turns the chosen dial, finer than its slider |
| Tap a number | Lets you type it, such as `1600` for ISO, `1/250` for shutter or `5200` for Kelvin |
| Double-tap a name | Puts that dial back |
| Pinch, or double-tap the picture | Zooms, up to single pixels |
| Hold the picture | Shows it without your changes |

| Tool | What is in it |
| --- | --- |
| Camera | ISO, shutter, temperature, tint and lens corrections, and the switch to sensor data |
| Light | Exposure, contrast, highlights, shadows, whites and blacks |
| Curve | One curve for everything and one each for red, green and blue |
| Colour, Mixer, Grading | All colours, eight single colours, and tints for dark, middle and bright parts |
| Detail | Texture, clarity, dehaze, sharpening and noise reduction |
| Effects | Vignette and grain |
| Style | The camera's looks, your own looks, and LUT files |
| Crop | Shape, turn, mirror, straighten and perspective |
| Masks | Up to four areas with their own changes: a gradient, a circle, or painted with a finger |
| Spots | Covers up to twelve specks |

**ISO and shutter** change the brightness as they would have when you took the photo. They cannot undo blur, or bring
back light that was never recorded. A photo taken in Pro on a phone with raw support also keeps the sensor data,
which holds more. Choose "Sensor data (raw)" to start from it.

**Save** always makes a copy. The original stays as it is, and your changes are there when you open it again.
A 360 photo can still be looked around in after editing, unless you crop, turn or straighten it.
"Copy look" puts the same look on another photo or video.

**Video** has the same tools apart from clarity, crop, masks and spots. "Cut" splits it at the line. Each piece has its own
look and can be removed or brought back. Drag a cut to move it.

## Gallery

The small picture beside the shutter opens the last photo, and the cross there leads to all of them.

| You do | It does |
| --- | --- |
| Tap a photo | Fills the screen. Swipe for the next, pinch or double-tap to zoom, tap once to hide the buttons |
| Press and hold a photo | Starts choosing. Tap more, then label, export, share or remove them together |
| Pinch the grid | Shows more or fewer photos in a row |
| Tap the magnifier | Searches names, labels and notes |
| Tap a colour, label or folder at the top | Shows only those. Tap again to stop |

The gallery starts with the photos de-cam took. "Show all photos on this phone" asks Android for the rest. Before
Android 10 only de-cam's own photos can be listed.

**Label** gives a photo one of six colours, any number of labels of your own, and a note. An edited or exported copy
gets the same ones. They are kept in de-cam, so other apps do not see them, and they are lost when de-cam is removed.

**Export** makes a copy and leaves the photo alone. Choose JPEG, WebP or PNG, the longest side, and the quality. "Save to gallery"
puts it beside the photo, "Save to" opens Android's list of places, and "Share" hands it to an app. Only JPEG
copies keep the camera details. Videos can be copied and shared, but not made smaller.

**Remove** moves photos to Android's trash, where they stay for about 30 days. Before Android 11 there is no trash, and they are deleted.

## Saving

Settings, "Where photos are saved":

- **Album** is the folder on the phone. Older photos stay where they are.
- **Choose a folder or memory card** puts a copy of each new photo there as well.
- **Sign in to Google Drive** puts a copy in a "de-cam" folder in your Drive. It waits for Wi-Fi unless you change that, and goes on by
  itself after a lost connection. This needs a [one-time setup](GOOGLE_DRIVE.md) by the owner of the app before it works.

Photos are always saved on the phone first. Removing one from the phone leaves its copies alone.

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
