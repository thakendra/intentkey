# IntentKey brand

**Tagline:** From typing to getting things done.

## Colours

| Name | Hex | Use |
|---|---|---|
| Gold | `#D4AF37` | The brand colour: buttons, highlights, active states, the icon, the keyboard accent (dark) |
| Black | `#0A0A0A` | Backgrounds: the app in dark mode, the keyboard, the icon, store graphics |
| Deep gold | `#8B6B00` | Gold for text and buttons on light backgrounds (bright gold on white fails contrast) |
| Light gold | `#F0D680` | Small accents on black (the wordmark in store graphics) |
| Ink | `#F2F0EA` | Text on black |
| Muted | `#BEB8A8` | Secondary text on black |
| Cream | `#FAF8F2` | Light-mode background |

Text pairs meet WCAG AA: black on gold 9.4:1, gold on black 9.4:1, white on deep gold 4.8:1.

## Look

- **Dark is the signature look.** New installs open in dark mode; Settings still offers Light and System.
- One gold thing per area: the main button, the selected chip, the active tab. Everything else stays neutral.
- Headlines in store graphics: white with one gold phrase ("Reply in **seconds**").
- Phones in store graphics: black body with a thin gold rim, on black with a soft gold glow.

## Icon

A gold keycap holding a black text cursor, on black. Source: `android/app/src/main/res/drawable/ic_launcher_foreground.xml`; store version: `graphics/icon-512.png`.

## Where it's set

| Place | File |
|---|---|
| App colours (light and dark) | `android/app/src/main/java/ai/intentkey/ui/theme/Theme.kt` |
| Keyboard colours | `android/app/src/main/java/ai/intentkey/ime/KeyboardPalette.kt` |
| Launcher icon, window colours | `android/app/src/main/res/values/colors.xml` |
| Play screenshots | `play-screenshots/make_play_screenshots.py` |
| Play icon and feature graphic | `graphics/make_brand_graphics.py` |
