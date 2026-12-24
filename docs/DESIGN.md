# Kindred design

Warm, quiet, literary. It should feel like a well-kept notebook by a fire, not a neon game.
Art (character portraits, app icon) was generated for Kindred with ChatGPT and is original.

## Colour (Material 3 roles)

| Role | Light | Dark |
|---|---|---|
| background | `#FBF6F3` warm paper | `#170A10` plum-black |
| surface | `#FFFFFF` | `#22121A` |
| surfaceVariant | `#F3E8E4` | `#311E27` |
| primary (coral, from the icon) | `#B8482F` | `#F2856C` |
| onPrimary | `#FFFFFF` | `#3D0F05` |
| tertiary (memory amber) | `#8A5A00` | `#F0C46E` |
| onSurface | `#2A1420` | `#F6ECE8` |
| onSurfaceVariant (muted) | `#6C5860` | `#BCA6AD` |
| outline | `#DCCBC5` | `#4B323C` |
| error | `#B3261E` | `#FFB4AB` |

The coral is only for primary actions and the user's own chat bubbles. Amber is kept for anything to do with memory ("Remembered", pins), so it always means the same thing.
Characters keep their own accent colour (set in the admin panel); it tints only their portrait frame.
No purple gradients, no glass blur, no emoji as icons.

## Type
- Headlines and story narration: Playfair Display. It gives the story feel.
- Everything else: Inter. Body text is 16sp, never smaller than 12sp, and it follows the user's font size.

## Spacing and shape
- 4dp grid. Screen padding is 20dp, gaps between cards are 12dp, and touch targets are at least 48dp.
- Corners: 24dp on cards and sheets, 20dp on chat bubbles (6dp on the corner next to the speaker), and fully round on chips and buttons.

## Foli, the guide
A fluffy baby moth whose wings are storybook pages: cream body, amber eyes, coral antennae, pink-edged wings with ink flowers. Original design, generated with ChatGPT for Kindred on 2026-12-23 and picked from six ideas. (An earlier fig-shaped version was dropped.) Sources and the script that cuts them into parts: `android/art/foli/`.

- **Built from parts.** Body with six faces, two wings, two antennae, plus six full poses (wave, point, cheer, read, sleep, love). Wings beat, antennae trail behind movement, eyes blink, the body breathes.
- **3D.** A depth map per picture drives a small shader (Android 13+): near parts slide further when Foli turns, and a light moves over the shape as the phone tilts. Older phones get a plain perspective turn.
- **Where it goes.** Floats where the player leaves it on the main tabs; sits on the reply tray or a page's bottom buttons elsewhere. Remarks there appear beside it, so they never cover the story.
- **Manners.** One tip per visit to a screen, basic tips only once ever, every bubble can be closed, and it can be switched off in Profile. It goes quiet when something serious is on screen. It never blocks a button for good: drag it away.
- **Reactions** live in one list: `reactionTo` in `ui/foli/FoliGuide.kt`.

## Motion
150–300 ms, only for feedback (sending, a memory pin) or navigation. Foli and the buddies are the exception: they use springs and move all the time, but only their own patch of the screen is drawn again.
Nothing may flash: a spinner waits 280 ms before it shows, content fades in, a face changes only while the eyes are shut, and growing text never makes the page scroll. The rules for new screens are at the end of `docs/AUDIT.md`. Reduced motion is respected: Compose animations follow the system animator scale.

## States, every screen
Loading (a skeleton or spinner where content will appear), empty (says what to do next), error (says what happened and offers a retry), offline (shows saved content and says it is offline), success (a short snackbar).

## Admin panel
Same palette in dark. Left navigation with Overview, Characters and Reports. Tables have search, filters, sorting and pagination. Bulk actions on reports. Every destructive action asks for confirmation first. The overview shows only numbers an admin acts on: open reports, characters and users.
