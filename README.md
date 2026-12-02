# CivMocks

A Kotlin Paper plugin for testing CivMC gameplay on **Leaf 26.1.2**. Use an ordinary Minecraft client. Group names work on first use, with no NameLayer or database service.

## Lodestone elevators

Stack lodestones in the same X/Z column. Each landing needs 2 non-solid blocks above it. The shaft can be blocked; travel skips unusable landings and stops at the nearest usable one.

| Input or command | Effect |
| --- | --- |
| Jump on a lodestone | Go up. |
| Start sneaking on a lodestone | Go down. |
| `/elevator mode click` | Right-click the pad underfoot to go up, left-click it to go down. |
| `/elevator mode jump` | Restore jump and sneak controls (default). |

## Reinforcement

| Command | Effect | Aliases |
| --- | --- | --- |
| `/ctr [group]` | Click an existing block with a reinforcement item to reinforce it. | |
| `/ctf [group]` | Hold a reinforcement item while selecting the mode. Blocks you place use that material. | `/fortify`, `/reinforce` |
| `/cta [group]` | Hold the block type in your main hand and the reinforcement item in your offhand. Run again with another block to add a rule. | `/advfort` |
| `/cti` | Toggle inspection. Click a block to see its reinforcement or `Not reinforced`. Both replies have a `Location: X Y Z` hover. | `/ctinfo`, `/info` |
| `/ctb` | Toggle bypass for breaking reinforced blocks, even with `/cti` on in creative. | `/bypass` |
| `/cto` | Leave reinforcement and inspection modes. | |
| `/ctclear x y z [x2 y2 z2]` | Op only. Clear stored records before replacing a fixture with `/fill` or `/setblock`. | |

- Omit the group to use your player name. Named groups do not need to exist.
- When you place with `/cti` on, the reply is for the block you clicked against. Click the new block separately to inspect it.
- Creating a reinforcement plays its material's placement particles, including in `/ctf` and `/cta`.
- Reinforcements survive restarts in the world's chunk data.
- Material strengths follow [CivMC's Paper config](https://github.com/CivMC/Civ/blob/5e183b1cd755a1ed357812438675fd7bc7d2b749/ansible/files/paper-config/plugins/Citadel/config.yml). Custom Aluminium, acid, and holograms are outside the mock.

## Group chat

| Command | Effect |
| --- | --- |
| `/g builders` | Send subsequent plain chat to `builders`. |
| `/g builders hello` | Send once to `builders` without switching channels. The sender and players listening to `builders` see it. |
| `/g` or `/local` | Return to ordinary chat. |
| `/local hello` | Send once to ordinary chat without switching channels. |

`/gc`, `/groupc`, `/groupchat`, and `/gchat` alias `/g`. `/localchat` and `/exit` alias `/local`. There is no membership check. In a bot test, wait for the chat echo before changing channels.

## Build

Use Java 25:

```sh
./gradlew test stageServerPlugins
```

Copy the jar from `build/server-plugins/` to the Leaf server's `plugins/` directory.

## Behavior references

- [SimpleAdminHacks elevators](https://github.com/CivMC/Civ/blob/5e183b1cd755a1ed357812438675fd7bc7d2b749/plugins/simpleadminhacks-paper/src/main/java/com/programmerdan/minecraft/simpleadminhacks/hacks/basic/GoldBlockElevators.java)
- [Citadel](https://github.com/CivMC/Civ/tree/5e183b1cd755a1ed357812438675fd7bc7d2b749/plugins/citadel-paper)
- [CivChat2](https://github.com/CivMC/Civ/tree/978a314fc975ad41cb81022e0263d3e7e32209c9/plugins/civchat2-paper)

CivMocks does not implement the lobby queue or `/spawn`.
