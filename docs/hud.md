# The HUD and "Personalizza HUD"

- `core/HudItems`: the list of everything on the HUD: name, the layouts it belongs to (DRIVE, RIDE, GUNS, FOOT), the jobs, where it stands by default (`home`). Also the editor's scenes: what is on the screen together.
- `core/HudPlaces`: `HudLayout` is what the player chose (preset, left-handed, the moved things as `HudPin`s, saved as one line in the settings, `hudLayout`); `HudPlaces` works it out for one screen: safe area, the camera's hole, left-handed, presets, a free place for what is new.
- `ui/Hud`: the one call to draw and to touch. `ui/HudEditor`: the page. `ui/HudView.sample` is what the editor shows for things that need a job.

## A new button
```kotlin
// core/HudItems.kt, in init
add(HudItem("torcia", "Torcia", DRIVE or GUNS, POLICE) { corner(202f, 166f, 58f, 38f) })   // dp in from the bottom right: middle x, middle y, width, height
// where you draw
Hud.at("torcia") { r -> key(r, "TORCIA") }            // r is only to be read there; one `at` inside another does not work
// where you touch
if (Hud.hit("torcia", x, y)) { ...; return true }
// drags: Hud.x("torcia", x), Hud.y("torcia", y) give the finger in your drawing's coordinates
```
Drawing code with a place of its own passes it: `Hud.at("azione", rect) { }`, `Hud.hit("azione", part, x, y)`.
In a layout the thing is not listed for, `at` draws it as it comes. Add what it looks like to `HudView.sample`, else the editor shows its name on a plain card.

## Rules the tests keep (`baker/HudLayoutTests`, 30 screens, both hands, four presets)
Nothing on anything it can be on the screen with, off the screen, on the camera's hole or where one aims; the trigger 90 to 190 dp from the corner; `pausa` cannot be hidden, shrunk, faded or covered; saved text comes back the same; every name used by the drawing code is on the list. Things that never meet say so with `never`.
