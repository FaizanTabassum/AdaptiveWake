# AdaptiveWake

- Default to Ponytail **ultra** unless the user overrides it. Reuse existing code, make the smallest complete change, run focused checks and keep replies brief. Distinguish simulations from real watch tests.
- Use Graphify for code navigation. Start with `graphify def SYMBOL`, `graphify callers SYMBOL` or `graphify outline FILE`. For broader questions use `graphify query "keywords"` (800-token default). Verify relevant source lines. If the index misses something or Graphify is unavailable, use targeted search.
- Reuse `graphify-out/graph.json`. Run `graphify update .` from the project root if missing or stale and once after source changes. Keep the index local. Avoid loading the full graph, report or build logs into context.
