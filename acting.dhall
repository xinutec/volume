{-
volume/acting.dhall — every operational script in this repository (`*.sh`,
`*.py`), classified, with a ceiling per class; a test needs no row when its path
says it is one. What the classes mean and when a ceiling may rise:
dev-lint/tables/acting_schema.dhall. The gate runs `dev-lint-fleet --acting .`:
a script with no row, a row for a file that is gone, or a class over its
ceiling fails the commit that causes it.
-}
let A = ../dev-lint/tables/acting_schema.dhall

let subject = A.subject

let Class = A.Class

in  { ceilings =
        -- acts: each row names what it becomes (automation-model items 13-15)
      { acts = 1
      , bootstrap = 0
      , by_design = 0
      , observes = 0
      , observer_checks = 0
      }
    , subjects =
      [ subject
              "deploy.sh"
              Class.Acts
              "builds the APK and installs it on a phone over adb: the phone-shells plan's target (automation-model item 14)"
          , subject "gate.sh" Class.OutOfScope ""
          , subject
              "probe.sh"
              Class.OutOfScope
              "an instrument: drives the RFCOMM probe app over adb"
          , subject "scripts/adb-port.sh" Class.OutOfScope ""
          , subject "scripts/btsnoop.py" Class.OutOfScope ""
          , subject
              "scripts/cold-read.sh"
              Class.OutOfScope
              "an instrument: one BMAP read over adb"
          , subject "scripts/drive_bose.py" Class.OutOfScope ""
          , subject "scripts/drive_jbl.py" Class.OutOfScope ""
          , subject "scripts/drive_sony.py" Class.OutOfScope ""
          , subject "scripts/insert_kotlin.py" Class.OutOfScope ""
          , subject "scripts/setup-hooks.sh" Class.OutOfScope ""
          , subject
              "scripts/shot.sh"
              Class.OutOfScope
              "an instrument: a screenshot over adb"
          , subject "scripts/smali_enum.py" Class.OutOfScope ""
          , subject
              "scripts/vendor_drive.py"
              Class.OutOfScope
              "an instrument: drives a vendor app for a protocol capture"
          , subject
              "scripts/watch-list.sh"
              Class.OutOfScope
              "an instrument: watches the app's list over adb"
      ]
    }
