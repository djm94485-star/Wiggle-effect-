# Wiggle Wallpaper

Live wallpaper that makes part of your photo jiggle like jelly when you touch or shake the phone.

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

- `Glass.kt`: the design system (theme tokens, `GlassDrawable` surfaces, glossy buttons, floating dock item, `GlassMenu` popup, glass slider thumb, ambient backdrop). Dark is the designed theme and the default; a light variant is used only when Android's system theme is explicitly light (`values-night/` holds the dark window theme)
- `MainActivity.kt`: same screen and handlers; the nine editor actions now live in a floating pill dock, option lists (Shape, Convert Point) open in a dark glass popup that sizes to its longest label, messages are glass toasts
- `ShapeEditorView.kt`: glass frame, rim light and violet accent on the editor panel
- While the popup is open, the content behind it is blurred on Android 12+; older versions just dim (no blur cost on weak GPUs)
- App icon: `res/drawable-nodpi/ic_fg_photo.png` (adaptive icon, dark red background `ic_bg`)

## Status
The Liquid Glass UI pass was written without a compiler or device available, so it has not been built or run yet. Report build or runtime problems.
