# The modded bank

How well the Builder's 🔍 Find and the Apprentice reach **other mods'** items, blocks and creatures. It needs no game, no model and no tokens: `python3 tools/modded_bank.py check` runs this checkout's own Python twins (`content_search`, `apprentice_match`) with a fleet of real public mods installed beside vanilla and Moddy. CI runs it on every pull request, and a drop below `floor.json` fails it.

| file | what |
|---|---|
| `fleet.json` | eight public content mods, each a public build fetched at run time from Modrinth's or CurseForge's CDN and checked by sha1. Nothing of a mod is committed here: no jar and no lang file. |
| `bank.jsonl` | 90 designed wishes about those mods (never a player's words), by category: exact names, misspellings, part of a name, two mods' same-named things, a mod's name as a qualifier, a description, each make they fit (event, rule, supplies, item, turn into), and `out` rows that must find nothing. |
| `kinds.jsonl` | designed wishes for "go to", "go to my" and "what's next". |
| `live-overlay.json` | creatures a live registry calls living that the lang file gives no sign of. |
| `floor.json` | the numbers `check` holds, by mod and by category. |

Commands:
- `fetch` then `check`.
- `score --misses` lists what a change got wrong.
- `show <mod>` prints one mod's snapshot, for writing a new wish.

Only each jar's English lang file is read, so a mod's loader and Minecraft version don't matter. A held-out half of each bank is kept elsewhere and scored by hand, never read while working.
