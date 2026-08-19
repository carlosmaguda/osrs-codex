# Codex

Writes your account state to JSON so you can read it with your own tools.

RuneLite already knows a great deal about your account that no interface shows you all at
once: which of the 358 sea charting tasks you have completed, which combat achievements
are ticked, which collection log sections are finished, how far along each minigame you
are. Codex reads that and writes it to a file.

## What it writes

`.runelite/codex/codex.json`, rewritten every few seconds while you are logged in:

| section | contents |
|---|---|
| `skills` | real level, boosted level and exact experience |
| `quests` | the state of every quest the client knows |
| `varbits` | every **named** varbit that is not zero, keyed by name — charting, combat achievements, collection log, minigames, music, pets |
| `inventory`, `equipment`, `bank` | your items, with a `placeholder` flag on bank placeholders |
| `killCounts` | boss and activity counts, read from the game messages the client already shows you |
| `freshness` | when each section was last seen, and how to refresh the ones that are not live |

Values are keyed by name, not by number: `SAILING_CHARTING_GENERIC_GLIDER_KHARIDIAN_SEA_COMPLETE`
rather than `18581`. The plugin bundles the client's own varbit name table for this.

## Freshness

Not everything updates at the same rate, and treating a three-week-old collection log as
current is how you end up acting on stale numbers. Each section reports when it was last
seen:

- **live** — skills, quests, varbits, inventory, equipment: refreshed every few seconds
- **on event** — the bank is only sent to the client while the bank interface is open;
  kill counts only arrive as chat messages

Sections that are not live carry a `refresh` field saying what to do about it, and they
are remembered across restarts so you do not have to open your bank every session.

## What it does not do

It only ever **writes local files**. It opens no ports, makes no network requests and
accepts no commands, so nothing outside the client can reach the game through it. Every
call it makes into the client is a getter.

## Configuration

Each section can be turned off. The raw varp array is available under Advanced, off by
default — it is only useful for tracking down state that has no named varbit yet.

## Licence

BSD-2-Clause.
