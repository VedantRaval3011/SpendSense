# 0005: Draw charts with Compose instead of Vico (for now)

**Status:** accepted, 29 Nov 2026

The specification lists Vico for charts. Every current Vico release (2.5.x, 3.x) is built
against Compose 1.10–1.12, while this project pins the Compose BOM 2025.09.01 (Compose 1.9).
Adding Vico would pull newer Compose libraries in transitively, mixing Compose versions inside
the app without anyone choosing to upgrade.

Phase 1 needs two simple charts: a category donut and side-by-side monthly bars. They are drawn
with Compose `Canvas` in `:core:ui` (`Charts.kt`), about 150 lines, with a plain-language
description on each for screen readers.

Revisit when the Compose BOM is upgraded deliberately (with AGP/compileSdk), or when Phase 4's
advanced analytics need zooming, scrolling or axis labels; at that point adopt the Vico version
that matches the project's Compose.
