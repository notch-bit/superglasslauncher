# Glass Launcher  (v1.0.0, made by notch-bit)

Lightweight launcher (no dependencies, no AndroidX) with a frosted-glass look.

## Features
- **Free-form home screen** (grid, default 4x6): app icons and widgets sit in any free cell.
- **Drag and drop**: long-press an app in the drawer, the drawer slides away, drop it on the home
  screen or the dock. Long-press anything on the home screen or dock to move it.
  While dragging, drop targets appear at the top: **Remove**, **App info**, **Uninstall**.
- **Widgets** (long-press empty space > Widgets): One UI-style Clock, Calendar and Battery cards,
  plus any widget installed on the phone. No fixed clock any more: the clock is a widget you can
  move, resize or delete.
- **Resize a widget**: long-press it and drop it back in the same place. A frame with a dot
  appears at the bottom-right corner; drag the dot. Tap elsewhere to finish.
- **Long-press empty space** on the home screen: Wallpaper, Home screen settings, Widgets.
- **Gestures**: double-tap empty space to turn the screen off (needs a one-time device-admin
  permission, lock only), swipe up for the drawer, optional swipe down for notifications.
- **Three glass styles** (Settings > Glass effect): **Clear** (almost see-through, crisp edge),
  **Frost** (light milky glass) and **Foggy** (thick, misty, extra blur). Applies to the dock,
  widgets, search bar, drawer and settings.
- **Widget picker with previews**: each widget shows its name, source app and a preview underneath.
- **Search bar under the dock**: on first launch the launcher tries to use Google's own Search
  widget (customise it in the Google app). Long-press the bar to customise the built-in bar
  (shape, colour, opacity, hint, mic) or to switch between the two.
- **Icon packs**: Settings > Icons. Works with ADW, Nova, Apex and GO-style icon packs
  (they appear in the list once installed). Apps a pack doesn't cover can get the pack's
  backgrounds, or keep their original icon.
- **App drawer**: search bar with a settings gear. Real background blur on Android 12+.
- **Settings**: Home screen, Gestures, App drawer, Glass effect, About.

## Build the APK with GitHub
1. Upload everything in this folder to a GitHub repo (keep `.github/workflows/build.yml`).
2. Actions tab > **Build APK** > **Run workflow** (also runs on every push).
3. Download **GlassLauncher-apk** from the finished run, unzip, install `app-release.apk`.

## Notes
- Turning off "Double tap to lock" removes the device-admin permission, so the app can be uninstalled normally.
- If you are ever unable to uninstall: Settings > Security > Device admin apps > Glass Launcher > deactivate.
- One home page, portrait only.
