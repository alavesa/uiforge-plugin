# ADR 0009: Scheduler abstraction, Folia declared unsupported

## Context
Paper offers Bukkit and Folia schedulers. The cursor engine runs per-player per-tick work and must never block
the main thread; the pack builder and web server run off-thread.

## Decision
A `Scheduler` interface in `plugin` with `runGlobal`, `runForPlayer(player, …)`, `runAsync`, `repeatGlobal`.
The Paper implementation uses `GlobalRegionScheduler`/`EntityScheduler`/`AsyncScheduler` (verified in the API),
which also work on non-Folia Paper. Despite that, `paper-plugin.yml` declares `folia-supported: false` for 1.x:
the HUD diff engine and the cursor session registry assume one tick thread, and we have no Folia server to verify
on. Model access from web threads goes through immutable snapshots and a single-writer queue drained on the
global tick.

## Consequences
- Folia support later is an implementation change behind the interface plus a verification campaign, not a redesign.
- No blocking IO on the main thread by construction: file writes and pack builds take the async path.
