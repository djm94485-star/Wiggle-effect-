# Wiggle Wallpaper

Live wallpaper that makes part of your photo jiggle like jelly when you touch or shake the phone.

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
The Liquid Glass UI pass was written without a compiler or device available, so it has not been built or run yet. Report build or runtime problems.
