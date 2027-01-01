# 0.9.3: uniform generated sections

Expose `VerticalSectionFactory.uniform` on the shared Minecraft 1.20.1/1.21.1
engine API. World generators can create worker-local native sections using one
palette entry instead of 4,096 individual block writes. Every call creates
independent block/biome storage. Initialize nonempty, block-ticking and
fluid-ticking counts exactly as individual native block writes would: native
palette recalculation alone uses different water counter semantics.

This does not admit a page, change dense arrays or select terrain. Tidal Terror
owns the decision that a foundation section is uniform and still runs its
original biome and coral decorators. The factory is not a Minecraft 26.1.2 API;
that line uses a different paletted-container factory and has no deep Tidal
Terror adapter yet.
