# 0.9.3 (unreleased): logical natural-spawn bounds

Native spawn dispatch checked selected positions against the dense chunk floor,
rejecting habitats below Y -64 even when those positions were inside Endless's
configured logical range. Use the logical lower bound for that dispatch guard
on all five supported targets, retaining native behavior when sparse mode is
inactive. Dense array origins and height remain unchanged.

This hook accepts positions selected by vanilla or a world-generation mod. It
does not sample the entire logical range, change species rules or increase caps.
Tidal Terror owns its bounded basin sampler and canopy habitat restrictions.
