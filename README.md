# Wiggle Wallpaper

Live wallpaper that makes part of your photo jiggle like jelly when you touch or shake the phone.

## v2.1: About, in-app updates, colour accuracy
- **About card** at the bottom of the app: current version, author, and clickable links to the GitHub profile and the repository.
- **Updater** (`Updater.kt`): tap **Current version** to check GitHub for a newer release. When one exists the row says so; tap it again to download, then confirm the system install prompt. The new APK installs over the existing version and keeps your data (including Saved Wallpapers).
- **Launch pop-up**: when a newer release exists, "Update available" appears as soon as the app opens (Update now / Later).
- **Monet colour accuracy**: the wallpaper now reports colours from exactly the part of the photo visible on screen (it is centre-cropped), decoded in true sRGB, so the system theme matches what you see. Wide-gamut (Display P3) photos are converted to sRGB before OpenGL, and the wallpaper is always drawn fully opaque.
- **Fixed signing key** (`app/wiggle-signing.p12`): Android only installs an update over an app signed with the same key, and CI used to sign every build with a random debug key. From v2.1 on every build uses this key. Going from an older build (v2.0 or earlier) to v2.1 needs one uninstall, because those were signed with a different key; after that, updates are in place.
- New permissions: `INTERNET` (check/download the update) and `REQUEST_INSTALL_PACKAGES` (Android asks once to allow installing updates from this app).
- Release flow is unchanged: edit `version.json` and push. The updater reads the latest GitHub **release**, so a version is only offered once its APK is attached.

## v2.0: Saved Wallpapers
- Tap **Save current** (first tile in the Saved Wallpapers card) to store the current photo and its wiggle area.
- Scroll the list and tap any preview to apply it. If Wiggle is already your wallpaper it updates by itself; otherwise the live-wallpaper picker opens.
- Long-press a preview to delete it. Identical setups are not saved twice.
- Storage: `files/saved/<id>.jpg|_t.jpg|.json` (`SavedStore.kt`). Applying copies the photo back to `bg.jpg` and the shape back to `ShapeStore`, the same data the live wallpaper already reads. Nothing else in the services changed.
- Note: applying replaces the current photo/shape, so tap Save current first if you want to keep an unsaved edit.

## v1.9: Monet Glass Fusion
One cohesive design system distilled from five references (smart-home glass panels, pastel nested settings card, segmented pill navigation, Material You tonal widgets). Monet stays the source of every colour; nothing in the logic, storage, services or permissions changed.

- **Tonal roles** (`Glass.CONTAINER / ON_CONTAINER / PILL_BG / PILL_FG`) are derived from the system Monet tones in light and dark, next to the existing accent / neutral tokens.
- **Dock**: inactive tools are bare white icons on the glass pill; the active tool (Add, Transform) grows a bright pill carrying an accent icon and its label. Long-press any icon to see its name.
- **Controls card**: one glass panel with nested rounded rows (concentric radii 28 / 20), tonal icon tiles, a live Area Size percentage chip and a lock-screen row.
- **Buttons**: Choose Photo is a clear glass pill, Set Wallpaper the single accent-gradient pill, both with leading icons, side by side.
- **Mixed surfaces**: glass for containers, tonal solid for chips / tiles / orbs, bright pill for the selected state.
- **Backdrop**: Monet aurora plus one soft diagonal light streak; drawn once by the window (the root view no longer paints it again).
- **Type scale** (`TextRole`): headline, title, body, label, caption, used everywhere.
- **Performance**: all shaders cached; only transform / alpha animate, except the dock pill width (tiny hierarchy). When battery saver is on, sheen, inner glow and entrance motion are skipped (`Glass.lite`).

## v1.8: Monet app theme + more satisfying glass
- The app itself now uses your system Monet colours (accent, tertiary, neutrals), in light and dark mode. Below Android 12 a violet/teal palette is used.
- Glass surfaces gained an inner edge glow, a diagonal sheen and a softer rim light (all cached shaders, no blur cost).
- Buttons, dock items and menus squish with a haptic tick and spring back; screen content and menu rows animate in with a stagger. Only transform and alpha are animated.

## v1.7: Monet colours follow the Wiggle wallpaper
The live wallpaper now reports its own colours to the system (`onComputeColors` + `notifyColorsChanged`), so Material You / Monet builds the theme from your Wiggle photo, exactly like a normal wallpaper.

### Releasing
Edit `version.json` (versionName, versionCode, notes) and push. GitHub Actions builds the APK and publishes release `v<versionName>` automatically; no manual release needed. `app/build.gradle.kts` reads the same file.

## v1.6: Liquid Glass UI (on top of the v1.5 Freeform Shape Editor)
The wiggle area is now an editable Bezier shape instead of a fixed circle.

- Start from Circle, Ellipse, Rectangle, Rounded Rectangle, Triangle, Hexagon or Custom Freeform
- Drag anchor points and Bezier handles; add, delete and convert points (sharp / smooth / symmetric)
- Close or open the path; drag an edge to bend or move it
- Transform box: free resize, stretch, rotate
- Pinch to zoom, Undo / Redo / Reset Shape
- Shape is saved automatically; old circle settings migrate to an editable circle

## Use
1. Open the app and tap **Choose Photo**.
2. Shape the wiggle area, then tap **Set Wallpaper** (choose home and lock screen).
3. Optional: turn on **Lock Screen Touch** in Accessibility (see `README_LOCKSCREEN.txt`).

## Build
`gradle assembleDebug` (JDK 17, Android SDK 35). GitHub Actions builds the APK on every push; download it from the run's Artifacts.

## Source
`app/src/main/java/com/wiggle/wall/`
- `BezierPath.kt`: shape model and templates
- `ShapeEditorView.kt`: editor view and touch handling
- `ShapeStore.kt`: saving, migration and mask generation
- `SavedStore.kt`: saved wallpapers (photo + shape presets)
- `WiggleService.kt`: OpenGL wallpaper and shader
- `WiggleTouchService.kt`, `WiggleAccessService.kt`: lock-screen touch

## Liquid Glass UI
The UI layer was restyled as a Liquid Glass interface; no app logic, routes, storage or services were changed.

- `Glass.kt`: the design system (tokens, `GlassDrawable` surfaces, glossy buttons, floating dock item, frosted bottom sheet, glass slider thumb, aurora backdrop)
- `MainActivity.kt`: same screen and handlers; the nine editor actions now live in a floating pill dock, option lists are glass bottom sheets, messages are glass toasts
- `ShapeEditorView.kt`: glass frame, rim light and violet accent on the editor panel
- Real behind-window blur is used for sheets on Android 12+ only when the system allows it; otherwise a more opaque frosted fill is used (no blur cost on weak GPUs)
- App icon: `res/drawable-nodpi/ic_fg_photo.png` (adaptive icon, dark red background `ic_bg`)

## Status
v2.0 sources were compile-checked with kotlinc against the Android 33 SDK stubs (the `R` class was stubbed). A full Gradle build and on-device run still happen only in GitHub Actions, so report any layout or runtime problems.
