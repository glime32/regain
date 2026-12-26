# Regain

Your world is mostly land that somebody flew over once. Regain finds it, sets it aside, and lets it grow back when a player returns, with the biomes and structures of your current Minecraft version. Everything a player left stays.

A Paper and Folia plugin. No external tool, no world to download, no list of claims required. *[Version française plus bas.](#français)*

<p align="center"><img src="docs/map.webp" width="800" alt="The map of a survival world in the hand: orange where a player left something, yellow where players stayed, green for the land that can grow back"></p>

## Why another one

The usual way is to stop the server, download the world and trim it with [MCA Selector](https://github.com/Querz/mcaselector), by time spent in each chunk. That number knows nothing about builds: a house where people stayed four minutes looks like a forest they walked through. On a real survival world, keeping only the chunks above five minutes would have lost 340 of the 2,227 Overworld chunks where a player had left something. Plugins that trim by claims have the opposite problem, they forget whoever never claimed.

Regain reads the blocks. The game itself only puts certain blocks in a forest, others in a village or a mineshaft. A torch in a forest was brought by somebody, and so was a chest without its loot, a named wolf or an oak door far from any village.

## What stays

- Every chunk with something a player left: a block the game does not put there, a chest somebody opened or filled, a tamed or named animal, an armor stand, a painting, a boat. Two chunks around it stay too.
- Every chunk where players spent more than five minutes, built on or not.
- Land protected by WorldGuard or GriefPrevention, even empty. With another protection plugin, the scan tells you that it cannot read its claims: builds stay anyway, empty claims do not.
- The surroundings of the world spawn, the main island of the End, the places you list in `config.yml`, and the ground under the players who logged out or sleep there.
- Anything that cannot be read, or that has been saved again since the scan. A block Regain does not know counts as brought by a player.

It rarely keeps too much either: on a brand new world, around every structure and every biome of 26.3, it took 5 chunks out of 89,624 for the work of a player.

## How it goes

1. `/regain scan` reads the files while people play, and changes nothing.
2. `/regain map` shows the result, on a map in your hand and in a large picture next to the scan. The one in your hand is blank after a restart. Stand anywhere and `/regain why` tells you why that chunk stays.
3. `/regain apply`, then restart when you like. The land is set aside before the server opens the world.
4. Not happy? `/regain undo` and a restart bring the old land back, except where somebody has built since. Happy? `/regain drop` deletes it. **The disk space comes back at that moment, not before.**

If the server is killed halfway, the work goes on at the next start. Tested by killing it at random times on a real survival world of 589,000 chunks, then undoing everything: every chunk came back identical to the byte.

## What to know before

- Make a backup anyway.
- A build made only of blocks found in nature, with no torch, no door and no chest, where nobody stayed five minutes, looks like nature. A dirt pillar will go. Put places you care about in `keep`.
- The land that grows back is made by your current version. After a Minecraft update that changed the terrain, there can be a visible edge where it meets the old land. On the same version it is the same land, give or take a few ore veins and tufts of grass.
- With a datapack that adds its own terrain, more land stays than needed. List its blocks in `natural-blocks`.
- Chunks last saved before Minecraft 1.18 stay.
- Structures that were emptied and left alone come back with their loot.

## Install

Paper or Folia 26.3, Java 25. Put `regain-1.0.0.jar` in `plugins/` and restart.

| Command | Needs `regain.admin` |
|---|---|
| `/regain` | what is going on in each world |
| `/regain scan [world]` | read a world |
| `/regain map [world]` | see the result |
| `/regain why` | why the chunk you are in stays, or not |
| `/regain apply [world]` | set the land aside at the next restart |
| `/regain cancel [world]` | change your mind before the restart |
| `/regain undo [world]` | bring it back at the next restart |
| `/regain drop [world]` | delete what was set aside |
| `/regain reload` | read the configuration again |

```yaml
lived-minutes: 5   # land where players spent more than this stays
margin: 2          # chunks kept around every build and claim
around-spawn: 10   # chunks kept around the world spawn
keep: []           # - world -500 -500 500 500
natural-blocks: []
```

A mistake in `config.yml` stops everything until it is fixed. Regain never guesses.

Messages follow the language of each player, English or French. To add one, copy `lang/en.yml` to `lang/de.yml` and translate it.

## Build

`./gradlew build`. The jar is in `build/libs/`. The list of what the game puts where, `natural.txt`, is written by `src/test/java/regain/Learn.java` from the structure files of the game and from land no player ever came near.

## Commissions

I write custom plugins for Minecraft servers. Contact: [glime32.github.io/portfolio](https://glime32.github.io/portfolio).

MIT licence.

---

## Français

Votre monde, c'est surtout du terrain que quelqu'un a survolé une fois. Regain le trouve, le met de côté et le laisse repousser quand un joueur revient, avec les biomes et les structures de votre version de Minecraft. Tout ce qu'un joueur a laissé reste.

Un plugin Paper et Folia, sans outil à côté, sans monde à télécharger, sans liste de terrains à fournir.

Sur l'image plus haut, la carte d'une survie : en orange ce qu'un joueur a laissé, en jaune là où des joueurs sont restés, en vert ce qui peut repousser.

**Pourquoi un de plus.** D'habitude, on arrête le serveur, on télécharge le monde et on le trie avec MCA Selector, au temps passé dans chaque chunk. Ce nombre ne sait rien des constructions : une maison où l'on est resté quatre minutes ressemble à une forêt traversée. Sur un vrai monde de survie, garder seulement les chunks au-dessus de cinq minutes aurait perdu 340 des 2 227 chunks de la surface où un joueur avait laissé quelque chose. Les plugins qui trient par terrains réclamés oublient ceux qui n'ont rien réclamé. Regain lit les blocs. Le jeu ne pose que certains blocs dans une forêt, d'autres dans un village ou une mine. Une torche en forêt a été apportée par quelqu'un, comme un coffre déjà ouvert, un loup avec un nom ou une porte en chêne loin de tout village.

**Ce qui reste.**
- Chaque chunk où un joueur a laissé quelque chose, et deux chunks autour.
- Chaque chunk où des joueurs ont passé plus de cinq minutes.
- Les terrains de WorldGuard et de GriefPrevention, même vides. Avec un autre plugin de protection, le relevé vous dit qu'il ne sait pas le lire : les constructions restent quand même, pas les terrains vides.
- Les abords du spawn, l'île principale de l'End, les endroits listés dans `config.yml`, et le sol sous les joueurs déconnectés ou qui dorment là.
- Tout ce qui est illisible ou enregistré de nouveau depuis le relevé. Un bloc que Regain ne connaît pas compte comme apporté par un joueur.

Il garde rarement trop : sur un monde tout neuf, autour de chaque structure et de chaque biome de la 26.3, il a pris 5 chunks sur 89 624 pour l'œuvre d'un joueur.

**Comment faire.** `/regain scan` lit les fichiers pendant que les gens jouent, sans rien changer. `/regain map` montre le résultat, sur une carte dans la main (vide après un redémarrage) et dans une grande image. `/regain why` dit pourquoi le chunk où vous êtes reste. `/regain apply`, puis un redémarrage quand vous voulez : le terrain est mis de côté avant que le serveur ouvre le monde. `/regain undo` et un redémarrage rendent l'ancien terrain, sauf là où quelqu'un a construit depuis. `/regain drop` l'efface : **la place sur le disque ne revient qu'à ce moment-là.** `/regain cancel` annule avant le redémarrage.

Si le serveur est tué en plein travail, il reprend au démarrage suivant. Essayé en le tuant au hasard sur un vrai monde de survie de 589 000 chunks, puis en annulant tout : chaque chunk est revenu à l'octet près.

**À savoir avant.**
- Faites une sauvegarde quand même.
- Une construction faite seulement de blocs naturels, sans torche, ni porte, ni coffre, où personne n'est resté cinq minutes, ressemble à la nature. Un pilier de terre partira. Mettez les endroits auxquels vous tenez dans `keep`.
- Le terrain qui repousse vient de votre version actuelle. Après une mise à jour qui a changé le relief, une limite peut se voir avec l'ancien. Sur la même version, c'est le même terrain, à quelques filons et touffes d'herbe près.
- Avec un datapack qui ajoute son propre terrain, il en reste plus que nécessaire. Listez ses blocs dans `natural-blocks`.
- Les chunks enregistrés avant Minecraft 1.18 restent.
- Les structures vidées puis abandonnées reviennent avec leur butin.

**Installer.** Paper ou Folia 26.3, Java 25. Mettez `regain-1.0.0.jar` dans `plugins/` et redémarrez. Une erreur dans `config.yml` arrête tout jusqu'à sa correction : Regain ne devine jamais. Chaque joueur lit les messages dans la langue de son jeu.

J'écris des plugins sur mesure pour serveurs Minecraft : [glime32.github.io/portfolio](https://glime32.github.io/portfolio).
