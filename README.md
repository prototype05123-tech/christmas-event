# GiftHunt - RIFTBOUND SMP Christmas event (Paper 1.21.11)

## Build
Needs JDK 21 and Maven.

    mvn clean package

The plugin is `target/GiftHunt-1.0.0.jar`. Put it in the event server's `plugins/` folder and restart.

## Test run (do this in order)
1. `/event setstart` standing where everyone should be teleported.
2. Stand where a gift should go, look at the ground/wall and run `/gift place common` (or `uncommon`, `rare`).
   `/gift list` shows all gifts (click one to teleport), `/gift remove` deletes the nearest one within 8 blocks, `/gift count` shows totals.
3. `/event bypass` to switch your staff bypass OFF so you are treated like a normal player (or test with a friend).
4. `/event start 3` runs a 3-minute test. Without a number it uses 90 minutes.
5. `/event standings` shows scores to staff only; `/event stop` ends early and announces the winners.
6. `/event reset confirm` wipes claims, removes the event items and makes all gifts visible again for the next test.

## Commands (permission gifthunt.admin, op by default)
- `/gift place <common|uncommon|rare>`, `/gift remove`, `/gift list [page]`, `/gift repair`, `/gift count`
- `/event setstart | start [minutes] | stop | status | standings | bypass | reset confirm | reload`
- `/event` is also available as `/xmas` and `/gifthunt` in case another plugin owns `/event`.

## Notes
- Staff with bypass ON can build and open containers; the lockdown applies to everyone else.
- Gift look, points, sounds, slots and cooldowns are in `plugins/GiftHunt/config.yml`. `/event reload` applies
  changes to gifts placed afterwards; existing gifts keep their look until removed and placed again.
- Allowed block use during the lockdown: doors, trapdoors, fence gates.
- Data is stored in `gifts.yml`, `claims.yml` and `state.yml` in the plugin folder.
