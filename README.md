# Better Cobblemon Battles

A small, movable panel for [Cobblemon](https://cobblemon.com) battles. It keeps track of field conditions, stat boosts
and what the opponent has revealed, and has a manual damage calculator. In wild and NPC battles it also estimates damage.

In battles against other players, Fair Play turns on by itself and hides all estimates. It has no off switch.

Minecraft 1.21.1, Fabric, Java 21, Cobblemon 1.8.0 or newer.

## Building

```
./gradlew build
```

On Windows, use `gradlew.bat`. The mod ends up in `build/libs`.

## Server settings

The mod works without being on the server. Server owners who install it can turn off the calculator in player battles, or
the whole mod, in `config/cobblemon_battle_panel-server.json`. Run `/reload` after changing it.

## Credits

A modified and extended version of [DeltaCalc](https://github.com/Shrek3294/DeltaCalc) by Shrek3294 and
[Cobblemon: Extended Battle UI](https://github.com/sveniik/CobblemonExtendedBattleUI) by sveniik, both used under the MIT
license. A substantial part of the added code was made with generative AI. See `CREDITS.md` and `LICENSE`.
