{-
volume/gate.dhall — this repository's commit gate.

Two modules, and the split is what makes the gate worth having. `:protocol` is
every byte of the vendor wire formats — and the thoth HTTP contract — with no
Android dependency, so its tests are plain JVM tests: they run here, in seconds, with
no phone, no pairing, no network and no headphones switched on. `:app` is transports
and screen. The organising line is device-independence, not "Bluetooth": the Mac's
audio arrives over HTTP and its parsing and its decisions are checked the same way,
against bodies captured from the live service.

The rows worth gating hardest are in `:protocol` — `Channels.kt`, whose tests are
the real SDP records read off the phone, and `DriversTest`, which replays recorded
transcripts through the real driver code. Both encode traps a later edit
re-introduces because the wrong thing looks reasonable: most vendor-looking UUIDs
are shared between vendors, the one task #783 labels "Bose proprietary" is on the
Sony too, and a device's reply to a write says nothing about whether it took.

**No flake of its own.** The Android SDK comes from recall's `#android` devshell,
the same borrowing `xinutec-infra/govee-android` does — a second unfree SDK
composition per repository buys nothing. The path is relative, so this works in
any clone that sits beside its siblings.

**`assembleDebug` and not `assemble`.** Release is signed with the debug key here
and nothing consumes it; building both would double the slowest row to gate an
artifact no one installs.

There is no instrumented-test row. Everything this repository knows how to check
without a phone is a unit test, and everything else needs headphones that are
powered on and in range — which is a measurement, not a gate.
-}
let G = ../dev-lint/gate/schema.dhall

in  { name = "volume"
    , checks =
          [ G.devLintBaselined "../"
          , G.Check::{
            , {-  ktlint expands its own globs, so they are passed through literally — a
                  shell glob would resolve against the working directory and match a
                  different set.
              -}
              name = "ktlint"
            , argv =
                G.inShell
                  "git+file:../recall?ref=HEAD#android"
                  [ "ktlint", "app/src/**/*.kt", "protocol/src/**/*.kt" ]
            , timeout_s = 900
            }
          , G.Check::{
            , {-  The device-independent suite, and the reason the module split exists:
                  no emulator, no SDK, no phone. Runs first because it is the fastest row
                  and the one most likely to catch a real mistake.
              -}
              name = "protocol tests (no device)"
            , argv =
                G.inShell
                  "git+file:../recall?ref=HEAD#android"
                  [ "./gradlew", "--console=plain", ":protocol:test" ]
            , timeout_s = 1800
            }
          , G.Check::{
            , {-  The whole unit suite. `testDebugUnitTest` and not a filtered variant:
                  a narrowed filter compiles the classes it skips, so a broken one stays
                  green until something else runs it.
              -}
              name = "unit tests"
            , argv =
                G.inShell
                  "git+file:../recall?ref=HEAD#android"
                  [ "./gradlew", "--console=plain", ":app:testDebugUnitTest" ]
            , timeout_s = 1800
            }
          , G.Check::{
            , {-  Kotlin that only the device compiles is where a probe rots: the unit
                  tests never touch MainActivity or Probe, so without this row an
                  android.bluetooth API change would surface only at install time.
              -}
              name = "assembleDebug"
            , argv =
                G.inShell
                  "git+file:../recall?ref=HEAD#android"
                  [ "./gradlew", "--console=plain", ":app:assembleDebug" ]
            , timeout_s = 1800
            }
          , G.Check::{
            , {-  ⚠ **The capture driver is typed and gated, and that is a correction.**
                  It was shell, and grew a state machine, retry loops, restore tracking
                  and an embedded Python XML parser — at which point FOUR preconditions
                  were missing at once and nothing anywhere went red, because shell has
                  no gate and a heredoc'd language is invisible to every engine here.
                  The worst of the four: it never checked which app was in front, and
                  drove a whole run into the agent console.

                  `--strict` rather than plain mypy: the faults were all "this value can
                  be absent and nobody said so", which is exactly what the optional-type
                  rules catch and what a permissive run would let through again.

                  ⚠ **`../recall#dev-python`, NOT `nixpkgs#mypy`.** #992: a bare
                  `nixpkgs#` goes through the flake REGISTRY, which follows the ambient
                  channel rather than any lock here — so the tool version drifts and a
                  green run is not reproducible from the repo. Worse in practice: it
                  *unpacks the channel*, and on 2026-08-26 that fired a nix auto-GC
                  wanting 43 GB on a store with 19 GiB free, which killed the check by
                  signal twice in a row and blocked a commit for ten minutes. The row
                  read `exit None`, which does not look like a version-pinning problem
                  at all. `recall`'s shell is pinned by its own lock and is already in
                  the store, because the ktlint row above uses it.
              -}
              name = "scripts type-check"
            , argv =
              [ "nix"
              , "shell"
              , "git+file:../recall?ref=HEAD#dev-python"
              , "--no-warn-dirty"
              , "-c"
              , "mypy"
              , "--strict"
              , "scripts/"
              ]
            , timeout_s = 900
            }
          , G.Check::{
            , {- `scripts/insert_kotlin.py` is the tool that puts a new Kotlin
                 declaration above the right block, and on 2026-09-12 it twice put one
                 between an existing `@Test` and its function: its walk knew about
                 comments and not about annotations. ⚠ **ktlint cannot catch that** —
                 the result is a well-formed file in which one test lost its `@Test`
                 and its neighbour grew a second one, so the only guard is the tool's
                 own cases. Type-checking it, which is the row above, said nothing.
              -}
              name = "the Kotlin inserter knows what a declaration carries"
            , argv =
              [ "nix"
              , "shell"
              , "git+file:../recall?ref=HEAD#dev-python"
              , "--no-warn-dirty"
              , "-c"
              , "python3"
              , "scripts/insert_kotlin_test.py"
              ]
            , timeout_s = 300
            }
          , G.checkTable "../dev-lint"
          ]
        # G.acting "../dev-lint"
    }
