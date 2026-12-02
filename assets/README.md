# Extracted Game Assets

The 133 PNGs in this directory are individual sprites or terrain pieces extracted from the two supplied 1024 × 1024 sheets. Checkerboard and solid sheet-panel colors, labels, and unused margins are removed from sprite assets. PNGs preserve alpha transparency; the grass/dirt textures and cave scene retain their actual terrain pixels.

The caption overlapping the goblin hurt/defeat frames is excluded during extraction. In-game item and entity names should be rendered as text separately, not baked into these sprites.

## Animated entities

Numbered files in an entity/state directory are ordered frames and share a consistent canvas size, so they can be rendered as an animation without changing the frame anchor:

- `characters/knight/walk/` — five walking frames.
- `characters/knight/attack/` — five attack frames.
- `enemies/slime/bounce/`, `idle/`, and `defeat/` — four frames per state.
- `enemies/goblin/run/` — four running frames.
- `enemies/goblin/attack/` and `hurt-defeat/` — five frames per state.

## Individual assets

- `items/weapons/swords/` — twenty separate sword variants.
- `items/equipment/grid/` — individual equipment icons; filenames retain their row and column in the source sheet, and empty cells are omitted.
- `items/potions/`, `items/ui-and-effects/`, and `items/coins-and-stacks/` — separate icons in source order. The row/column suffix preserves each item’s source position.
- `terrain/grass-dirt/` — six separate terrain pieces; `terrain/cave/scene.png` is the actual cave artwork, not a sheet background.

`src/Main.java` loads the knight walk/attack frames, goblin and slime animations, coin/XP/potion/sword pickups, grass tile, and cave scene at runtime. Start the game from the project directory so the `assets/` folder can be found; after compiling into `out`, run `java -cp out Main --self-test` to check asset loading and core gameplay without opening the window.

## First playable controls

- The knight runs and attacks automatically until manual input is used.
- `A`/`D` or the left/right arrows move the knight; `W`/up arrow jumps; `J` or `X` attacks.
- Manual input takes control for three seconds after the last action, then the game returns to automatic combat. `Space` pauses and `Escape` exits.