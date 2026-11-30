# HynelToken 1.0.0

A standalone Paper plugin for Hynel SMP. PlayerPoints is not used or modified.

## Target
- Minecraft / Paper API: 26.3
- Java toolchain: 25
- Economy hook: Vault-compatible Economy provider (soft dependency)

## Features in this starter build
- PvP kill reward: configurable Token amount.
- Anti-repeat reward: per killer/victim cooldown.
- Daily Token earning cap.
- Optional denied worlds and same-world requirement.
- Token balance stored in `playerdata.yml`.
- GUI shop configured in `shop.yml`.
- One-way Token -> Vault exchange configured in `exchange.yml`.
- `/token`, `/token shop`, `/token exchange`, `/token top`.
- `/token admin give|take|set|reload`.

## Build
Install JDK 25 and Gradle 8.14+ (or a compatible newer Gradle), then run:

```bash
gradle build
```

The plugin jar will be in `build/libs/HynelToken-1.0.0.jar`.

## Install
1. Ensure the SMP server is Paper 26.3 and running Java 25.
2. Install a Vault-compatible economy plugin and Vault/VaultUnlocked as required by that economy plugin.
3. Put the built HynelToken jar into `plugins/`.
4. Restart the server.
5. Edit `plugins/HynelToken/config.yml`, `shop.yml`, `exchange.yml`, and `messages.yml`.
6. Run `/token admin reload` after editing config files.

## Commands
- `/token` - show own balance
- `/token shop` - open Token Shop
- `/token exchange` - exchange the configured Token amount for Vault money
- `/token top` - show leaderboard
- `/token admin give <player> <amount>`
- `/token admin take <player> <amount>`
- `/token admin set <player> <amount>`
- `/token admin reload`

Permission: `hyneltoken.admin` (default OP). Player command permission is `hyneltoken.use` (default true).

## Important notes
- There is intentionally no Vault-money-to-Token conversion.
- The current build uses local YAML storage. If the SMP network has multiple backend servers that must share one Token balance, do not install this YAML build on all backends expecting synchronized balances; a shared MySQL storage layer must be added/configured first.
- The cooldown and daily earning counters are in-memory in this starter build and reset on server restart. The persistent Token balance does not reset.
- The source project is provided for building. It has not been compiled or runtime-tested in this environment because only JDK 21 is available here; Paper 26.3 requires the Java 25 toolchain for this target.


## HynelToken 1.1.0 updates
- PlaceholderAPI expansion: `%hyneltoken_balance%` (requires PlaceholderAPI).
- `/token balance [player]` and `/token reload`.
- Shop entries now include pickaxes, armor and weapons; configured enchantments are applied as real item enchantments.
- Daily earned totals and same-victim cooldown timestamps are persisted in `playerdata.yml` across restarts.

Build target: Java 25 and the configured Paper 26.3 API coordinate. Verify the exact Paper API build available to your server before deployment.
