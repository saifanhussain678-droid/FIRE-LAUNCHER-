# Minecraft-style launcher UI previews

## Java title screen (`docs/minecraft-title-screen.html`)
* Pre-rendered 360° panorama (6 cube faces, 2560px each) in `docs/assets/panorama/{day,sunset}` — rotates like the real Java title screen, very light on phones.
* Re-render: `node render_panorama.mjs` drives `tools/mc_ui/panorama_render.html` in headless Chromium (see script header); faces are flipped vertically and sampled with a raw `samplerCube` shader.
* Tilted 3D side panels (finger / gyro parallax), Java 1.21-style sub-screens with 3D flip transitions.

## Live voxel preview

`python3 tools/mc_ui/build.py` → `docs/minecraft-ui-preview.html` (single self-contained file).

* Real-time three.js voxel world (176×176 blocks, AO, animated water, clouds, day/sunset/night), rendered at full device pixel ratio (up to 4K) with auto quality fallback.
* Always landscape: on a portrait phone the whole UI is rotated 90°.
* Pages flip in 3D (Home, Versions, Mods, Shaders, Packs, Skins, Accounts, Multiplayer, Singleplayer, Music, Options, Screenshots, Console).

## Credits / licenses
* Block textures: **Pixel Perfection Chorus Edition** — CC BY-SA 4.0 (`textures/LICENSE-PixelPerfectionCE-CC-BY-SA-4.0.md`). Grass/leaf textures are tinted.
* Font: **Monocraft** by Idrees Hassan — SIL OFL 1.1 (`vendor/LICENSE-Monocraft-OFL.txt`), ASCII subset.
* **three.js** r160 — MIT (`vendor/LICENSE-three.txt`).

## Nemesis Launcher (`nemesis_template.html` → `docs/nemesis-launcher.html`)

Living cherry grove background: `art/cherry_grove_bg.png` (AI-generated Minecraft-style
cherry grove picture) animated by a WebGL shader — the build derives a sway mask
(R = cherry leaves, G = grass, B = sky) so canopies sway, grass waves and sunlight flickers,
while pixel petals fall from the trees on a 2D canvas. White UI: account bar on top, bottom dock with
all buttons in one row (multicolour icons), right box with the red title + emblem, version
selector and PLAY below. Build with `python3 tools/mc_ui/build.py`.

Cherry textures (`cherry_leaves.png`, `cherry_log.png`, `cherry_log_top.png`) are from
[VoxeLibre](https://github.com/VoxeLibre/VoxeLibre): cherry wood/tree textures by
Nova_Wostra, refined by EmoryNB; cherry blossom particles by Wbjitscool, refined by
EmoryNB — licensed CC BY-SA 4.0. Flower textures (pink_tulip, allium, azure_bluet) are
from PixelPerfectionCE (CC BY-SA 4.0).
