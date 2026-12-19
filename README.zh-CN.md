# Curvemeow

Curve Mesh Overlay Workspace

[English](README.md) · 简体中文

Minecraft Java 1.20.1 · Forge 47.x · Beta 0.5.5 · [LGPL-3.0-only](LICENSE.txt)

Curvemeow 是一个在 Minecraft 创造模式下修改方块形状的 Mod，支持单个方块和跨方块的整体切补。

切补时可用三角面、四边面或两者的组合划分区域，选取其中一块移除或补回;
平面和曲面可以混用，曲面由面上的插值点确定（三角面 6 点，四边面 9 点，采用二次 Lagrange 插值）;

单个方块的切补过程可保存为模板（下图石头和橡木用的是同一套切法）

![石头和橡木应用同一套切补模板后的效果](images/sunlit.png)

体素笔用于在方块内部增删小方块，最小边长为 1/16 格（目前只支持边界与网格对齐的直角实体）

贴纸可用纯色或其他方块的纹理，贴满整个面或面上自定义的一块区域（例如公路上的车道线）
贴纸与底材共用同一张曲面，方块的形状和碰撞范围不变

| 体素编辑 | 木板纹理和纯色贴纸 |
| --- | --- |
| ![方块内选中的一个小格](images/voxel-locked.png) | ![石头正面的木板纹理和黄色标线](images/decal-painted.png) |
