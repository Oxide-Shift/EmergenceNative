# Emergence Native artwork for other front ends

Three pieces, the way Cocoon and Steam-style launchers assemble an entry:

| File | Size | What it is |
|---|---|---|
| `hero.png` | 1920 x 1080 | Background only. The hole sits low in the middle so the logo stands in the light above it |
| `logo.png` | 1960 x 600, transparent | The seal and the name; the launcher lays it over the hero |
| `icon.png` | 1024 x 1024 | The seal on a plain dark red field, full bleed (launchers round the corners) |

All of it is the project's own work: the Breach seal the app draws, generated blood, cracks and embers, and the
CGF Locust Resistance display face. No game artwork, game logo or screenshot is used, so these can be shared
freely with the project (GPL-3.0, like the rest of the repository).

Regenerate with `powershell -File tools\brand\Make-Brand.ps1` (Windows; draws with .NET's WPF, nothing to install).

## On the device

The app carries the same three files (`frontend/assets/brand`: the hero at full size, icon 512, logo 1294 x 396;
3.4 MB) and saves them as `hero.png`, `icon.png` and `logo.png` to **Pictures > Emergence Native** on its first
start (`BrandKit.java`). Settings > Other launchers saves them again if they were deleted. After the app is
removed and installed again the earlier pictures belong to the old install, so the new one adds a second set.
