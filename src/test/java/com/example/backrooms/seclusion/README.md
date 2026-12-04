# Seclusion checks (Forge 1.20.1, Java 17)

## Primary entry points

From the project root, use `gradlew regressionTest` for the regression suites or
`gradlew check` for the standard verification lifecycle (`.\gradlew` in PowerShell).
The standalone scripts below are optional helpers, not the main build/test entry
points, and do not prepare their own Gradle dependencies.

## Optional standalone PowerShell helpers (Windows PowerShell 5.1+)

`run-seclusion-tests.ps1` invokes **javac/java only**, reusing the existing
`build/classpath/runServer_minecraftClasspath.txt` and compiled project dependencies.
It compiles only the two seclusion classes, their helpers and these tests, with
implicit compilation disabled. No Gradle or game server is started.

Both this script and `../world/level0/run-regen-tests.ps1` support:

* `-JavaHome <JDK directory>` (optional): use this JDK, otherwise `JAVA_HOME`,
  otherwise resolve `java` and `javac` with `Get-Command` on `PATH`. Both tools must
  be available; compilation targets Java 17. An invalid configured JDK is an error,
  not a reason to silently select a different installation.
* `-ClasspathFile <file>` (optional): use an existing mapped classpath file instead
  of the default above. Entries may be on separate lines or separated by the
  platform classpath separator (`;` on Windows). Relative parameter paths and
  relative classpath entries are resolved from the project root derived from
  `$PSScriptRoot`, independently of the caller's working directory.
* `-CompileOnly`: skip test execution. Combine with `-KeepOutput` to inspect or
  reuse the compiled classes after the script returns.
* `-KeepOutput`: retain the unique output directory and print its path, including
  after a compile/test failure. Otherwise a `finally` block removes that directory
  on success or failure, including with `-CompileOnly`.

Each invocation creates its own GUID-named directory under
`[IO.Path]::GetTempPath()`. Compilation and tests run with that directory as their
working directory; test JVMs also use it as `java.io.tmpdir`, keeping bootstrap
logs and temporary files out of the project. The caller's location is restored
before cleanup. The existing build outputs are only read.

Main classes, package `com.example.backrooms.seclusion`:

* `SeclusionStateTest`: defensive snapshot copies, owner/dimension/common-anchor
  policy, per-dimension pair baselines, reset and external-team restoration policy.
* `SeclusionNetworkTest`: real Netty EmbeddedChannel, write promises, bundle
  recursion/flattening, mixed PlayerInfo preservation, chat session key/signature
  roundtrip, untouched PlayerChat, dropped-spawn handoff, wire entity IDs,
  passenger filtering, client team lifecycle, relative-movement pairing base.
* `SeclusionTeamsTest`: real Scoreboard + NBT journal, restoration after group
  changes/restart, newer admin assignments/leaves, deleted teams, hash collisions,
  preservation of unrelated/ambiguous legacy `br_*` teams.
* `SeclusionTrackingLayoutTest`: existing mapped tracker field types and the
  matching production SRG names. Argument: existing `build/createMcpToSrg/output.tsrg`.
* `SeclusionConvergenceTest`: delayed outbound execution and final client state:
  - queued show -> actual hidden rewrite -> latest visible with no tracked entities;
    actual rewritten-listing feedback forces TAB and team repair despite equal baselines;
  - reverse HashMap buckets (hook 16 before player owner 15), delayed owner Add,
    mandatory-owner hook deferral until the outbound stream contains that owner, and removal/retry;
  - an online, policy-visible but untracked distant shooter in Level 0/Overworld:
    optional-owner arrow passes without spawning its owner, hook defers; isolation
    still suppresses the arrow when that shooter's policy is hidden;
  - same-dimension respawn preserves other player-history (with/without KEEP_ALL_DATA),
    whereas a dimension-changing respawn clears the old ClientLevel history;
  - handler reinjection over an already populated client Scoreboard; authoritative
    REMOVE+CREATE clears a hidden old member even with an empty new mirror;
  - 4095/4096 input boundary after team expansion, ordered output through the real
    vanilla bundle unpacker/packer, and parent write completion/failure for each fragment.
    Negative control: the vanilla decoder rejects an unsplit 4097-child bundle.

## Required live acceptance (not replaced by these tests)

Use a copy of a world, two clients and the packaged reobfuscated mod. Repeat TCP
and integrated/LAN, including online-mode signed chat:

1. Login already in Level 0 outside a common anchor: no entity, no TAB entry;
   messages both ways still work. Repeat after some signed messages already passed.
2. Enter/leave a common R0/R1/R2 anchor while walking, crouching, swimming,
   equipped and riding. Check head/pose/equipment/effects and movement immediately
   after reappearance. No drift from a doubled relative-movement delta.
3. Fire arrows/tridents before crossing visibility boundaries. Existing tracked
   projectiles disappear/reappear, far/untracked ones are never spawned manually.
4. Respawn, change dimensions, teleport far within the same dimension, retrack,
   switch spectator, and test both enabled dimensions concurrently.
5. Original admin team -> isolation -> changed anchor groups -> exit/logout/restart.
   Repeat with `/team join`, `/team leave`, deletion of the original team and a
   player with no original team. Verify server and client scoreboards.
6. Stop/start integrated worlds without restarting the JVM. No old pairs, tabs,
   holders, team leases or timers should carry over.

The only reflective bridge is **read-only**, on the server thread, resolved via
Forge's `ObfuscationReflectionHelper` and SRG names. It reads actual vanilla
`seenBy` and the last broadcast position base. If unavailable, a WARN disables
synthetic pairing for that server; vanilla retracking/relogin is required. This
failure is explicit, not a silent privacy bypass.

## Residual constraints

* No live client/server acceptance or reobf launch is performed by this script.
  Full server event ordering and Forge runtime name remapping need that acceptance.
  Dependencies are the already compiled project classes; this is not a full-project
  build and does not validate concurrent changes outside the seclusion scope.
* Signed PlayerInfo must remain client-side for vanilla signed chat. `listed=false`
  hides vanilla TAB, **not identities from a modified client**. Team definitions
  and parameters also remain visible; only hidden member names are removed.
* Team collision still uses the existing first-anchor grouping; overlapping anchors
  are not a pairwise-equivalent team relation. Scoreboard is single-membership:
  original team membership is restored, but its gameplay rules are temporarily
  replaced while isolated, as in the existing approach.
* The restoration journal is additive `ForgeData` under
  `backrooms:seclusion_team`, not a registry or world SavedData change. It supports
  normal save/restart and clone recovery, not transactional consistency across
  independently written player/scoreboard files after a crash. Old unmarked
  `br_*` teams and previously lost original memberships are not guessed/repaired.
* Snapshot publication is once per server tick plus relevant lifecycle/tracking
  events, not an atomic hook on every anchor/block movement. Existing entity
  cleanup is reconciled at the configured interval. Sound halo remains heuristic.
* Mixed passenger ordering, very delayed event loops, other mods replacing the
  connection pipeline and potion/explosion side effects need in-game coverage.
  A brief transition can suppress a relative move before the configured cleanup
  pass; drift/jitter under repeated sub-interval boundary crossings is not claimed
  fixed without live acceptance. Off-thread entity-join paths are not read from
  the worker; StartTracking and the next server tick repair their policy, so an
  exotic loader/mod can still have a transient initial projectile leak.
* Client-player knowledge means an Add emitted before a dependent projectile on
  the connection's ordered stream, **not an application-level remote ACK**. Repair
  processes players before owned projectiles, but only FishingHook (mandatory
  player owner in vanilla 1.20.1) waits for an emitted owner Add. Optional-owner
  projectiles such as arrows remain visible from untracked distant shooters if
  permitted by isolation policy. No distant owner is spawned to satisfy a projectile.
* Splitting an expanded bundle preserves order and waits for all fragment writes,
  but does not preserve all-or-nothing client processing across bundle boundaries.
  A transport write failure remains a connection failure, not a replay guarantee.
* Authoritative team refresh sends REMOVE before CREATE even to an unknown client
  team. Vanilla 1.20.1 logs an `unknown team` warning and returns for that REMOVE;
  it is nonfatal. The convergence test mirrors that branch against a real Scoreboard.
* Convergence tests use the production listing/order/gating helpers and actual Netty
  handlers, plus a minimal client-effect model; they do not instantiate a live
  MinecraftServer/ClientLevel or prove full Forge event ordering.
