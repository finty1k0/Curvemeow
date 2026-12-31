# Curvemeow

<img align="right" src="images/2101.png" width="220" alt="Curvemeow mascot">

Curve Mesh Overlay Workspace

English · [简体中文](README.zh-CN.md)

Minecraft Java 1.20.1 · Forge 47.x · Beta 0.6.5 · [LGPL-3.0-only](LICENSE.txt) · [Third-party notices](NOTICE.txt)

Curvemeow is a Minecraft mod for cutting and filling individual blocks or an entire selection in Creative mode.

Triangles and quads divide the selection into regions that can be removed or filled individually.\
Flat and curved faces can share a boundary. Curved faces use quadratic Lagrange interpolation through six points on a triangle or nine on a quad.

A curved ramp can span several blocks and still be edited as a single surface.\
The world stores the result per block, while collision and crosshair targeting follow the actual slope.

A template records the cuts and fills made to one block. The stone and oak planks below share the same template.

![The same cuts applied to stone and oak planks](images/sunlit.png)

The voxel brush adds or removes cubes as small as 1/16 of a block per side within a grid-aligned solid.

Decals apply a solid color or another block’s texture to a whole face or a custom area, such as a lane marking.\
The decal and the base material share one surface, leaving the shape and collision bounds intact.

| Voxel editing | Wood texture and a solid-color decal |
| --- | --- |
| ![A single cell selected inside a block](images/voxel-locked.png) | ![An oak texture and a yellow stripe on the front face of a stone block](images/decal-painted.png) |

## Surface rendering

Update both sides to 0.6.5 for protocol 9. Saved cell geometries remain authoritative. The client decodes geometry and collision hulls in the background and applies updates in order across frames. Shared control nets feed independent 16³ render sections. Only matching interior walls in one section are discarded. Lighting and texture sampling stay local to each block. The original block model covers missing indices, independent edits and pending sections.

Add-ons can query immutable sections through `ClientGeometry.section`, build a section from a local snapshot with `SectionGeometry.build` and obtain textured quads through `CarvedModel.faces`. Resolve materials again after resource reload.

## Path selections

Hold the selector and press **B** for box, column or tube mode. Columns add blocks to the left, right, above and below the graded centerline. Facing +Z, left is +X. Vertical runs use that same heading. Tubes use distance from the block center to a 3D segment. Both modes include the rasterized spine and rounded ends. Crossings and reversals select a block once.

Right-click to append, use **N / Shift+N** to cycle nodes, Shift+right-click to move one, Backspace to delete it and Ctrl+Z to remove the last node. Enter confirms and Esc cancels. Reopen settings with B to adjust the path. The outline guides the eye and nearby block grids show exact membership. Selecting a path creates no geometry.

Selections belong to the current dimension and editor session. Mask memory, construction work, material, group and geometry checks still apply. Cuts, fills, decals and undo must stay inside the selection. For very long routes, model in segments. Add-ons can read nodes, directions and distances from `Tool.selection(dim).path()` when a path is active. Box selections have a null path.

## Large selections

Pick both corners with the selection tool. You can move beyond render distance between picks. Both ends are included. When client chunks are missing, the server streams selection geometry on demand. The preview and edit share a continuous surface across clipped, world-aligned 16×16×16 sections. The full outline remains visible with detailed grids nearby. Use matching client and server builds (wire protocol 9).

**Remote selections may generate new terrain.** Preview, placement, undo and recovery may temporarily load chunks. Tasks release their own tickets when finished. Minecraft handles saving and unloading. Player render distance and tickets held by other mods remain unchanged.

Configure `[selection]` in the world's `serverconfig/curvemeow-server.toml`. The default `remoteAccess = "OWNER"` permits remote loading for the singleplayer owner in creative mode. Set `"CREATIVE"` to include other creative players or `"OFF"` to disable temporary loading. Each dimension defaults to 8 held target columns (`maxTickets`) and 2 new requests per tick (`ticketsPerTick`). The game may also load neighboring chunks.

Add-ons can call [ChunkAccess.open()](src/main/java/io/finty/curvemeow/server/ChunkAccess.java) on the server thread. Retry acquisition on later ticks and close the handle on every exit. For a multi-column preview validate each loaded page with `BatchEdits.validatePage`, then check the entire plan with `validateGroups`. Use `submit` for placement.

Press Esc to cancel a scan or a pending edit. Applied changes roll back in batches. Each commit creates one undo entry. Select the corners again and preview if another edit changed the blocks. If remote access is disabled and a job pauses, bring the affected chunks back into range. Geometry, memory and storage budgets still apply.

## Surface coverage

New cross-block edits can retain a shared surface ID, integer world origin and original face controls. A cell with mixed sources stays independent. Reshaping a single cell removes its association without changing the rest of the surface. Paint and group changes keep the link. Undo and redo restore it with the block.

Region MPDs still contain complete per-block geometry. Optional `0 CM_SURFACE_1` and section-based `0 CM_SURFACE_2` comments store each region's share of the coverage with geometry checksums. Empty sets disappear on save. Missing or invalid links do not change the shape or collision. Existing worlds load without inferred links. Older versions can ignore the comments and lose them on resave.

## Add-on API

Add-ons should use `EditorUndo.register` for shared undo and `render.PathLines` for path guides. Rebuild against 0.6.5 using `SnapGrid`, `Coordinates`, `Materials` and `BatchEdits.Snapshot.stamp()` for grid settings, coordinates, materials and cell versions.

## Developer checks

Use JDK 17. Run `./gradlew check` (`.\gradlew.bat check` on Windows) for regression tests and dependency checks without launching the game. Use `architectureCheck` to check dependencies alone. Run `./gradlew runGameTestServer` to test Forge undo dispatch, batch history and the pause, cancellation and completion of external tasks in an isolated world under `build/gameTest`.

---

This code was written with AI assistance.

**This is a beta release. Use it with caution and back up your Minecraft worlds.**
