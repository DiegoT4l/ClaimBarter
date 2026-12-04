# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A Paper plugin that trades a physical item for GriefPrevention claim blocks, with
no Vault and no balances. Single Maven module, six classes, ~18 KB jar. The
scope is deliberately narrow — see `ROADMAP.md` "Not planned" before proposing
features.

## Build and test

```bash
./mvnw clean package     # jar lands in target/ClaimBarter-<version>.jar
./mvnw -B verify         # what CI runs
```

**JDK 25 or newer is required to build**, even though `maven.compiler.release`
is 21. `paper-api` for Paper 26.x ships Java 25 class files that a JDK 21
`javac` cannot read; the output still targets Java 21 so one jar runs on both
Paper 1.21.x (Java 21) and Paper 26.x (Java 25). Do not "fix" this mismatch by
raising `release`.

CI runs the unit suite through `./mvnw -B verify`. A successful build or unit
test run does not replace live verification: run the jar on a real Paper server
next to GriefPrevention and exercise `buy`, `sell`, `info`, and `reload`, then
restart to confirm claim block totals survived. Never report a behavioural
change as verified from a build or the unit tests alone.

### Tests

The JUnit Jupiter 6.1.3 tests are in `src/test/java` (`BarterSettingsTest`,
`MessagesTest`, `BarterServiceTest`, `BarterCommandTest`, and
`ClaimBarterPluginTest`). They use MockBukkit `mockbukkit-v26.3` 4.130.0 and
Mockito 5.25.0. Mockito is attached by Surefire as a `-javaagent`, with its jar
path resolved by `maven-dependency-plugin:properties`; self-attaching is
deprecated on JDK 21+.

GriefPrevention is not part of MockBukkit. Tests mock it with Mockito, assign
`GriefPrevention.instance` and its public `dataStore` field, and back
`PlayerData`'s bonus pool with real state. Reset `GriefPrevention.instance` to
`null` after each test.

Tests run against a different Paper API than compilation: Surefire replaces
`paper-api` with `${mockbukkit.paper.version}` (`26.3.build.200-stable`, the
`Paper-Version` in MockBukkit's jar manifest). A newer API build adds registries
MockBukkit has no data for, causing `ServerMock` startup to fail with “Null JSON
element ... MockBukkit / MC version mismatch?”. Bump `mockbukkit.paper.version`
together with `mockbukkit.version`, never with Dependabot's `paper-api` bumps.

The test JVM must be JDK 25. On JDK 27, Byte Buddy's reflective class injection
is unavailable and `MockBukkit.load(ClaimBarterPlugin.class)` fails with “No jar
file selected”. CI uses JDK 25; to compile locally with a newer JDK but run tests
on JDK 25, use `./mvnw -B verify -Djvm=/path/to/jdk-25/bin/java`.

MockBukkit turns `UnimplementedOperationException` into a skipped test rather
than a failure, so every test run must report `Skipped: 0`. CI enforces it with
`.github/scripts/test-report.sh`, which fails the build on any skipped test and
writes a per-class summary to the job summary. Its
`ItemFactory.createItemStack(String)` is unimplemented; `BarterSettingsTest`
stubs it through a `ServerMock` subclass. `ClaimBarterPlugin` is deliberately
non-final because MockBukkit loads plugins through a generated subclass.

## Architecture

`ClaimBarterPlugin` (the only public class) owns three fields that `load()`
rebuilds wholesale on every reload:

- `BarterSettings` — an immutable record validated at construction from
  `config.yml`. Every bad value throws `InvalidSettingException` here rather
  than at the point of use, and the plugin disables itself rather than running
  on a config it cannot honour.
- `Messages` — the `messages:` block, rendered through Adventure's legacy
  ampersand serializer.
- `BarterService` — all trade logic; holds the settings snapshot, so it must be
  recreated whenever settings are.

`BarterCommand` is the only caller of the service and resolves every outcome
through `BarterService.Result` (a message key plus alternating key/value
placeholders). It caches `plugin.messages()` at the top of `onCommand`, so after
`plugin.load()` it must re-read — the old instance is stale.

### Invariants that are easy to break silently

- **`PlayerData.setBonusClaimBlocks()` does not persist.**
  `GriefPrevention.instance.dataStore.savePlayerData()` must follow it or the
  change is lost on reload. This is the single easiest way to write a plugin
  that appears to work while quietly eating players' items.
- **Transaction ordering is a safety property, not style.** Buying takes items
  first and grants blocks second; selling removes and persists blocks first and
  hands over items second. A failure mid-transaction must cost the plugin, never
  the server. `SECURITY.md` treats a change that defeats this as a
  vulnerability, not a bug.
- **Only the bonus pool is ever written or sold.** Blocks a player accrued by
  playing are never sellable — that would turn idle time into an item faucet.
- **Only stacks `isSimilar` to the configured template, in the main inventory,
  count as currency.** A bare material in `currency.item` means plain stacks
  only, so anything with item meta is skipped; an item string with components
  means exactly those components and no others. Armor, offhand, and ender
  chests are not searched. Both are intentional (`README.md`, "What it
  deliberately does not do").
- **The command argument is always what the player hands over** — `buy` counts
  items, `sell` counts blocks. This avoids the rounding trap where asking for
  150 blocks at 100-per-item silently charges two items.

### Config and resources

`src/main/resources` is Maven-filtered, so `plugin.yml` draws name, version, and
description from `pom.xml`. Any literal `${...}` added to a resource will be
substituted.

`saveDefaultConfig()` never overwrites an existing server `config.yml`. Adding a
new key therefore has to survive its absence:

- Settings keys pass a default to `config.getInt`/`getString`/etc. in
  `BarterSettings.from`.
- Message keys have **no** defaults — a key missing from an upgraded server's
  config renders `&cMissing message: <key>` to the player. Adding one is a
  user-visible change worth calling out in the commit.

All player-facing text lives in `config.yml` under `messages:`. Never hardcode a
player-facing string in Java.

## Code style

Allman braces, package-private classes except the plugin entry point, and
Javadoc that explains *why* a decision was made rather than restating the
signature. Match it — it mirrors GriefPrevention's own style.

## Branching and releases

```
feature/*, fix/*  --(squash)-->  dev  --(ff-only)-->  staging  --(ff-only)-->  main
```

- **Pull requests target `dev`.** Never commit directly to `staging` or `main`.
- **Promotions are `--ff-only`.** Squashing would collapse the conventional
  commits `release-please` reads; a merge commit makes it duplicate changelog
  entries. If a fast-forward is refused, rebase — do not merge.
- PRs are squash-merged, so **the PR title is the commit message** and CI lints
  it against Conventional Commits. Types: `feat`, `fix`, `docs`, `refactor`,
  `perf`, `test`, `build`, `ci`, `chore`. Optional scopes: `barter`, `config`,
  `messages`, `command`, `gp`, `build`. Subject starts lowercase, no trailing
  period.
- **Never bump `<version>` in `pom.xml` and never edit `CHANGELOG.md`.** Both
  are generated by `release-please` from commits on `main`. Pushing to `staging`
  publishes an `-rc.N` prerelease; the prerelease workflow asserts it committed
  nothing, so anything that writes to the repo there will fail the build.
