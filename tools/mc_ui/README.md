# 3D Minecraft-style launcher UI preview

`python3 tools/mc_ui/build.py` → `docs/minecraft-ui-preview.html` (single self-contained file).

* Real-time three.js voxel world (176×176 blocks, AO, animated water, clouds, day/sunset/night), rendered at full device pixel ratio (up to 4K) with auto quality fallback.
* Always landscape: on a portrait phone the whole UI is rotated 90°.
* Pages flip in 3D (Home, Versions, Mods, Shaders, Packs, Skins, Accounts, Multiplayer, Singleplayer, Music, Options, Screenshots, Console).

## Credits / licenses
* Block textures: **Pixel Perfection Chorus Edition** — CC BY-SA 4.0 (`textures/LICENSE-PixelPerfectionCE-CC-BY-SA-4.0.md`). Grass/leaf textures are tinted.
* Font: **Monocraft** by Idrees Hassan — SIL OFL 1.1 (`vendor/LICENSE-Monocraft-OFL.txt`), ASCII subset.
* **three.js** r160 — MIT (`vendor/LICENSE-three.txt`).
