# Original meshes in M6S (2026-11-16)

How a supplied triangle mesh (glTF + .bin, its own UVs and textures) gets into the game as it is: not re-boxed, not
voxelised, not decimated, its textures at their source size. The deployable shield is the first user.

Nothing here was run in the game. What is proven offline: the converted file is the right way round and textured
(previews drawn from the converted file itself), the collision boxes cover the mesh (audit), and the mod builds.
Shader-pack (Oculus) behaviour is unknown.

## The pieces

| what | where |
|---|---|
| converter (glTF -> `.m6mesh` + textures) | `tools/make_mesh_assets.py` (the `MESHES` table at its top) |
| offline renderer, six-view sheets | `tools/mesh_preview.py` |
| shield plates, free placement, crouch, vault sheets | `tools/shieldcrouch_preview.py` (the older `shield_mesh_preview.py` is superseded) |
| shipped meshes | `src/main/resources/assets/m6s/meshes/NAME.m6mesh` |
| shipped textures (source size) | `src/main/resources/assets/m6s/textures/mesh/NAME.png` |
| staged meshes (converted, in no jar) | `out/mesh_20261116/staging/` |
| previews | `out/mesh_20261116/*.png` |
| runtime | `client/mesh/`: `Mesh`, `Meshes` (loader), `MeshRenderer`, `MeshRenderTypes`, `MeshTexture` |
| the shield's use of it | `client/ShieldMesh`, `client/ShieldAnim`, `client/ShieldBlockRenderer`, `client/SetClient` |
| audit | `tools/m6s_audit.py` ("the original meshes" section) |

No Blender is installed; the converter reads the accessors with numpy. Nothing is downloaded.

## Why this renderer

A small triangle-mesh renderer through vanilla's entity pipeline (`MeshRenderer.draw` into a `MultiBufferSource`),
not Forge's `forge:obj` baked models:

- One path for everything. A thing in the hands, moving, and standing as a block is drawn by the same call with the same
  shading, so nothing changes look at a hand-off. A baked block model is lit by the chunk mesher (one of six face
  shades, per face direction), an entity is lit by its normals: the two never match on a slanted surface.
- Per-vertex normals from the source, the lightmap value of where it stands, the game's two entity lights.
- Parts can turn about their own hinge every frame; a baked model cannot move.
- The render types are vanilla's entity cutout / translucent shader shards (`RENDERTYPE_ENTITY_CUTOUT(_NO_CULL)_SHADER`,
  `RENDERTYPE_ENTITY_TRANSLUCENT_SHADER`), lightmap + overlay, `NEW_ENTITY` format, QUADS (a triangle is sent as a quad
  whose last two corners coincide). Embeddium does not touch entity drawing. Oculus replaces those programs by the
  shader shard, so these types should follow vanilla's own; this is reasoning from how Oculus hooks in, NOT a test.
- The one difference from `RenderType.entityCutout`: the texture is filtered and mipmapped (`MeshTexture`), because a
  2048 px sheet drawn 200 px wide with nearest sampling crawls.
- Cost: every triangle goes through the vertex consumer each frame (the shield: 6105 triangles = 24 420 vertices per
  shield per frame). No per-frame allocation in the mesh code beyond pose-stack pushes. No triangle was removed. If
  many meshes are on screen at once and it shows in the frame time, the fix is a VBO per mesh, not decimation.

`forge:obj` remains fine for a static item icon or decoration; it is not used here.

## Model space (the convention every mesh is converted to)

- blocks; 1 source metre = 1 block; never rescaled
- `+y` up; `+z` the BACK (the side the owner stands on: handles, grips, screens); `+x` the right of someone standing
  behind it
- origin: on the floor under its middle, so a placed one is drawn at its cell's `(0.5, 0, 0.5)`
- the supplied glTFs already carry Siege `(x, y, z)` -> glTF `(x, z, -y)`. Do not assume it: look at the preview. Use
  `"turn"` (degrees about y) when the back is not at +z and `"origin"` (a source point) to put the origin right.
- a hinge is a part's `pivot` (a point) and `axis` (a direction) in model space; `MeshRenderer.draw(..., turns, ...)`
  takes degrees per part index. Read real pivots from the skin (`--info` prints every bone's bind pivot and x axis).

## Adding a mesh gadget: the steps

1. `py -3.13 tools/make_mesh_assets.py --info NAME` (or a path to a .gltf): bones, their vertex bounds and pivots,
   materials, textures, bounds.
2. Add or edit its entry in `MESHES` (make_mesh_assets.py):
   - `gltf`: path under the material folder (`M6S_MESH_SRC` overrides the folder)
   - `ship`: `True` puts it in `src/main/resources` (and the jar); `False` only stages and previews it
   - `origin`, `turn`: see above
   - `tilt`: degrees about x, before the turn, for a mesh supplied lying flat (the Black Mirror: 90)
   - `carve`: `[{"part", "material", "boxes", "expect"}]`: the source's triangles lying wholly inside one of the boxes (source
     coordinates) become a part of their own with a material of their own (a pane the source keeps in the frame's material).
     No triangle is added or dropped; `expect` is how many it must take
   - `materials`: per source material `{"tex": shipped name or None, "mode": CUTOUT | TRANSLUCENT | HIDDEN, "double": bool,
     "tint": rgba}`. `HIDDEN`: its triangles stay in the file (nothing is ever dropped) and are not drawn: for a helper
     shape of the source that is no part of the thing (the Kona station's material 1). Glass must be `TRANSLUCENT` with a tint alpha below 255, or it is drawn as a painted plate.
     Only the diffuse texture is shipped; normal and specular maps are not used (do not wire specular to roughness).
   - `parts`: `None` for one rigid part, or `{"name": {"bones": [...], "pivot": (x, y, z), "axis": (x, y, z)}}`. Every
     bone that owns vertices must be in exactly one part. A vertex goes with its heaviest bone.
   - `points`: named points (grips, contact points): explicit source coordinates, or `("bone", index)`.
3. `py -3.13 tools/make_mesh_assets.py NAME`. It refuses to write if the triangle count differs from the source.
4. LOOK at `out/mesh_20261116/NAME_views.png`: front/back, up/down, which side the handles are on, that lettering
   reads the right way (a mirrored mesh shows mirrored text). Fix `turn` / `origin` and convert again.
5. Draw it:
   ```java
   Mesh mesh = Meshes.get("NAME");                 // client/mesh; loaded on first use, dropped on resource reload
   ps.pushPose();                                  // stack at the model's origin, +z its back
   MeshRenderer.draw(mesh, ps, buffers, light, OverlayTexture.NO_OVERLAY, turns /* float[] by part, or null */, 1f);
   ps.popPose();
   ```
   - as a block: give the block a block entity and a `BlockEntityRenderer` (`ShieldBlockRenderer` is the pattern;
     override `getRenderBoundingBox` when the mesh leaves its cell; make the block's own model empty with a particle)
   - as an entity: call it from the entity's renderer
   - from a level stage event: also call `MeshRenderer.finish(mesh, bufferSource)` afterwards
   - alpha below 1 draws the whole mesh see-through (a placement ghost)
   - `mesh.point("grip_l")` gives a named point; `mesh.part("wing_l")` a part index
   - the eight-argument `draw(..., turns, alpha, hide)` leaves out the parts whose bit is set in `hide` (bit i: part i):
     a part that is drawn somewhere else this frame (the armour plate in a taker's hands) or is not there any more
6. If it blocks: shape it from the mesh (measure in px, write the boxes in the block, add a check to the audit that
   the mesh's vertices are inside them: see the shield's).
7. `py -3.13 tools/m6s_audit.py build/libs/m6s-1.0.0.jar` checks every shipped `.m6mesh` (format, indices, unit
   normals, bounds, textures present and not shrunk).

## What is converted now

| name | source | triangles | state |
|---|---|---|---|
| `shield` | DeployableShield 160908906114 (standing) | 6105 | shipped, used; parts `top`, `mid_hi`, `mid_lo`, `base`, `grips` (split by 160908789952's bones, 2026-11-16) |
| `shield_deploy` | DeployableShield 160908789952 (10 bones) | 6181 | staged, unused (its wing split is not the motion; its bones are the reference for `shield`'s split) |
| `rook_armor_pack` | Rook 22439849202 | 6260 | shipped, used (2026-11-16, `client/KitClient`): turned 180 (the cover's hinge away from the carrier); parts `body`, `lid` (the soft cover + its handle as one rigid part, about bone 9's pivot), `plate_a`, `plate_b` (the mesh has two plates, not five) |
| `kona_station` | Thunderbird 357483124940 | 2520 | shipped, used (2026-11-16): one part; material 1 (the untextured disc and column) is in the file with mode HIDDEN and is not drawn (`out/rookkona_20261116/kona_material1.png` shows both) |
| `kona_station_extra` | Thunderbird 364434139671 | 4930 | staged; use unknown |
| `mira_mirror` | Mira 42501503868 | 13608 | shipped, used (2026-11-16, `siege/BlackMirror`, `client/MirrorMesh`): `tilt` 90 stands it up (canister low, handles and canister at +z), origin the middle of the frame's contact plane; 2026-11-17 re-split (`parts` with `claims`) into `body`, `wing_l/r`, `handle_l/r`, `lever_l`, `catch_r`, `canister`, `needle`, four `piston_*`, eight `pin_*` and `pane` (the three window slabs, carved); canonical hash `9f152f5c…` unchanged (the audit holds it) |
| `mira_mirror_plate` | Mira 42501503883 | 36 | staged, used nowhere: the same three slabs again, thicker and nearer the wall, same opaque brown diffuse; nothing says it is the glass |

The Finka meshes are an operator's hands and body, not a gadget: not converted.

## The armour pack and the Kona station, as built (2026-11-16)

- `client/KitAnim` (poses and ticks, its header has the timelines), `client/KitClient` (who carries, sets down, takes a
  plate, takes a station up; the hands; the ghost), `client/KitRenderer` (the standing entities). Previews:
  `py -3.13 tools/rookkona_preview.py` -> `out/rookkona_20261116/`.
- The pack's cover opens about the rig's own pivot; that the axis runs along the long edge and the 110 degrees are this
  mod's (no clip). Nothing else of either mesh moves: the station's legs have real pivots and stay as supplied.
- Their items have no model in a hand (as the shield kit): in the hands they are the meshes.

## The shield, as built (2026-11-16: plates and free placement, shieldcrouch)

- One mesh (`shield`) for the hands, the set-down, the block and the pick-up. No swap, no scale. Its finished look is the
  user's approved one: `tools/mesh_canon.py` hashes every triangle as drawn (corners, normals, uvs, material), and the
  audit holds that hash (`6ccbf55d…`, 6105 triangles) - splitting it into parts did not change it.
- Parts (`make_mesh_assets.py` "split"): `top` (with `grips` riding on it), `mid_hi`, `mid_lo`, `base`. Each vertex
  goes with the bone of the nearest vertex of the skinned deploy mesh 160908789952 (every static vertex has one within
  0.05 mm; no triangle straddles two parts). Bones 0/2 top, 7/9 upper middle, 6/8 lower middle, 1/3 base and rails, 4/5
  grips (`방패_본별정점_재검증.json`). No pivot or hinge: the plates slide.
- Renderer: `MeshRenderer.draw(..., turns, alpha, hide, moves)` - `moves` is a shift per part (three floats a part),
  applied before its turn and carried by its children; the other gadgets' turn-only calls are unchanged.
- Motion: `client/ShieldAnim` (its header has the timeline). Carried, the lower plates are stowed up against the front of
  the top plate (each plate's bottom at the top plate's: 0.243 / 0.526 / 0.690 up); set down, the top plate goes to its
  place by tick 11, the plates slide down from tick 8 (Expand) and the base meets the floor at 14 (Plant). `plates()`
  keeps the telescope closed (a plate never leaves a gap under the one above it, never goes below the one under it).
  Pick-up: the plates slide back up 8..15 (a proposal: no footage), then the fold. All zero = the finished mesh.
- Sounds (`siege/Cues.SHIELD`): Expand at 8, Plant at 14 (wood switch), PickUp at the take, Equip / Unequip when the
  kit comes into / leaves the hand (`siege/GadgetDraw`), Destruction when knocked down. Server durations unchanged
  (18 set, 20 pick).
- Placement: free (`siege/ShieldGeom`): the point aimed at (1/64 block), the top it stands on (a slab's half), the
  placer's yaw (1 degree). Collision: `DeployShieldBlock.BOXES` turned by that yaw and cut into the cells it reaches
  (1 px columns per cell, `ShieldGeom.raster`), held by each cell's block entity (dynamicShape); a foot standing in a
  slab's cell is held by the cell above. TACZ and Superb Warfare clip against those collider shapes (TACZ's
  `BlockRayTrace.getBlockHitResult` calls `ClipContext.getBlockShape`; SBW builds a `ClipContext` with `COLLIDER`).
- Previews: `py -3.13 tools/shieldcrouch_preview.py` -> `out/shieldcrouch_20261116/` (deploy frames, 17/33/81 degree
  placements with the collision, the crouch behind it, the vault). `tools/shield_mesh_preview.py` is superseded.

## The Black Mirror, as built (2026-11-16; free placement, the glass states and the far side the same day)

- `siege/MirrorGeom` (the numbers and the one transform every side uses: the centre on the wall's installer-side face,
  u/v/w local axes, the window, the frame, the canister, the far finish), `siege/BlackMirror` (placing, the glass states,
  the canister, bullets, blasts, charges' surface), `siege/BlackMirrorBlock` + `BlackMirrorBlockEntity` (2 to 6 cut cells,
  each with the centre and the wall it was), `client/MirrorRenderer` (each cell's wall with its share of the window cut
  out, drawn from the block entity because the window can be anywhere; the anchor draws the device), `client/MirrorMesh`
  (the one draw), `client/MirrorAnim` + `client/MirrorClient` (carried, put in, the hands, the ghost, the hands on the
  canister). Previews: `py -3.13 tools/mirafix_preview.py` -> `out/mirafix_20261116/` (states, far side, footprint);
  `py -3.13 tools/mira_preview.py` -> `out/mira_20261116/` (in the hands, putting in). The block's particle models, the two
  glass textures and the icon: `py -3.13 tools/make_mirror_assets.py`.
- The mesh's part `pane` (the source's three slabs with a brown board diffuse: not glass) is never drawn. The glass is
  drawn over the same slabs with `textures/mesh/mira_glass.png` (whole: front viewers only) and
  `textures/mesh/mira_glass_cracked.png` (cracked: both sides). Both are NOT original: drawn by make_mirror_assets.py.
- Not original either: the far side's finish (a metal bezel round the window on the far face, the far pane 0.03 inside it,
  the reveal lined in the frame's own metal texture): the original frame is for a wall a hand thick, a Minecraft wall is a
  block. Nothing of the canister or the handles is copied to the far side.
- Mesh points `canister_a`, `canister_b`, `valve` (2026-11-16, measured from the canister's vertices): MirrorGeom.CANISTER
  and VALVE hold them (the audit checks).
- 2026-11-17 ("miracorr"): the parts move. `make_mesh_assets.py` gained `claims` (a part takes the vertices of given bones
  inside a box, before the plain bone owners: a pin's rod skinned to the frame, a handle on its wing, one piston of the
  four on bone 1) and a per-part `parent`; the finished look's canonical hash is the same (`9f152f5ca563195d…`, audit).
  `client/MirrorAnim` (its header has the timeline) cocks the parts before the put-in (pins drawn back 0.20, pistons out
  0.06, wings folded 8 degrees, lever and catch open), seats the wings at contact, presses the pistons and drives the
  pins on the Plant clip's measured hits, shuts the lever and catch at the last hit; all zero is the finished mesh. Until
  the mirror is in its wall the slabs are drawn as the source's opaque board (the working surface). The canister: the
  hand twists the valve, the gauge needle falls, the pistons drive and the glass is pushed out until POP. Every travel,
  angle and order is this mod's design (no clip, no footage). Previews: `py -3.13 tools/miracorr_preview.py` ->
  `out/miracorr_20261117/`.
