# Curvemeow

Curve Mesh Overlay Workspace

English · [简体中文](README.zh-CN.md)

Minecraft Java 1.20.1 · Forge 47.x · Beta 0.5.7 · [LGPL-3.0-only](LICENSE.txt) · [Third-party notices](NOTICE.txt)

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

## Surface coverage

New cross-block edits can retain a shared surface ID, integer world origin and original face controls. A cell with mixed sources stays independent. Reshaping a single cell removes its association without changing the rest of the surface. Paint and group changes keep the link. Undo and redo restore it with the block.

Region MPDs still contain complete per-block geometry. Optional `0 CM_SURFACE_1` comments store each region's share of the coverage with geometry checksums. Empty sets disappear on save. Missing or invalid links do not change the shape or collision. Existing worlds load without inferred links. Older versions can ignore the comments and lose them on resave.

---

This code was written with AI assistance.

**This is a beta release. Use it with caution and back up your Minecraft worlds.**
