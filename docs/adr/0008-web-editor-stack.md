# ADR 0008: Web editor: vanilla TypeScript + Vite, no CDN

## Context
The editor must be embedded in the jar, work offline, stay small and be maintainable. Candidates: React,
Preact, Svelte, vanilla TS.

## Decision
Vanilla TypeScript with a small in-house component helper (~150 lines) and Vite for bundling. Rationale: the
editor is one canvas plus a handful of panels; its complexity is in geometry and sync, not in view updates. No
framework keeps the bundle around 150 kB, avoids a second rendering model next to the canvas, and removes an
upgrade treadmill. Ajv is the only runtime dependency (schema validation, ADR 0004). All assets are bundled;
`index.html` ships a strict CSP with no remote origins. Tests: `node --test` for logic, Playwright for e2e.

## Consequences
- More hand-written DOM code; mitigated by keeping panels declarative data → render functions.
- Switching to Preact later is a contained change because state lives in a plain store, not in components.
