# Changelog

## 0.2.1 (31 December 2026)

Tested on an emulator only.
[Download](https://github.com/Yada912/de-cam/releases/tag/v0.2.1).

- **Fixed:** on Android 10 and 11 the buttons at the top of the editor could not be seen, although they still worked.
- **A gallery** in the app: photos by day, full screen with zoom, video playback, search and filters. "Edit" opens the editor, and
  closing it leads back to the gallery.
- **Colours, labels and notes** for one photo or many at once.
- **Export** as JPEG, WebP or PNG in smaller sizes, to the gallery, any folder or another app.
- **More places to save:** an album you name, and copies to a folder, a memory card or Google Drive. Drive needs a
  [one-time setup](docs/GOOGLE_DRIVE.md) by the owner before anyone can sign in.
- Edited copies keep the hour the photo was taken. Some were listed too late.

## 0.2 (29 December 2026)

Tested on an emulator only.
[Download](https://github.com/Yada912/de-cam/releases/tag/v0.2).

- **Automatic mode**, on from the start in Snap: it reads the scene and sets brightness, colour and shutter. The
  button at the top names what it sees, such as Portrait, Backlight, Night or Text.
- Photos may gather light for longer in dim rooms, where they used to come out dark, and wait for brightness and
  colour to settle. The flash is measured before the photo.
- **Clear text** makes writing in photos and scans easier to read. It is a switch, and off from the start.
- **360 and panorama** take photos by themselves while you turn, more of them the slower you go. An arrow shows where
  to go next, dots show what is missing, and a small map shows the picture so far.
- All panorama photos are lined up with each other at the end, so the circle closes without doubled edges.
- **An editor for photos.** It opens after each photo and has everything from exposure and curves to masks and spot
  removal. The original is always kept.
- An edited 360 photo stays a 360 photo, unless it is cropped or straightened.
- Raw photos can be edited from the sensor data.
- Videos can be cut, and each piece can have its own look.

## 0.1 (27 December 2026)

First public version. Tested on an emulator only.
[Download](https://github.com/Yada912/de-cam/releases/tag/v0.1).

- Camera engine on Camera2 with one stream shared by viewfinder, video, scanner and monitors.
- Modes: photo, video, scan, audio, both cameras, panorama, photo sphere, long exposure, time-lapse, slow motion.
- Focus that follows faces, taps that expire, and a lock for focus and brightness.
- Snap with photo styles, and Pro with manual control, LUTs, bracketing and live monitor screens.
- Sound with microphone choice, equaliser, filters and limiter, as WAV or M4A.
- Offline scanning of codes and text, with product names from Open Food Facts.
- Every colour, size and button can be changed in Settings or as JSON.

What is unproven or missing is in [docs/STATUS.md](docs/STATUS.md).
