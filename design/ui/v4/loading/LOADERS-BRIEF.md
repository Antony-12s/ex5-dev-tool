# Loader components brief (EX5 Dev Tool)

Goal: ten loading indicators from the approved mock `design/ui/v4/loading/loading-gallery.html` (+ `loading-gallery-t3.png`,
`loading-gallery-slow.png`, `radar-icons.png`; look at the PNGs with vision_analyze and read the HTML/CSS for exact sizes,
timings and colours). Build them as real Android views. Each agent writes only its own files, in its own worktree.

## Rules for every loader

- Plain Java, package `com.ex5.devtool`, new top-level files only. Do NOT edit MainActivity.java, build.sh, or any existing file.
  The parent wires them into pages later and adds your tests to build.sh.
- Custom `View` (or small `LinearLayout`/`FrameLayout`) subclasses drawn with Canvas/Paint/Path or `ValueAnimator`. No libraries, no resources
  (the app builds its UI in code). Colours and sizes come through the constructor or setters as ints (dp already converted by the caller
  unless a method says dp). Standard colours: accent `#5aa2ff`, USB green `#7fe0a0`, track/line `#3a3a34`, raised `#24241f`, inset `#0d0d0c`,
  text `#ecebe5`, muted `#aeaba1`. Never orange.
- Animate only transform-like things (rotation, translation, alpha, draw offsets) from ONE `ValueAnimator` per view (repeat infinite,
  linear/ease as in the mock). Start in `onAttachedToWindow`, stop in `onDetachedFromWindow` and while `getWindowVisibility() != VISIBLE`
  or the view is not shown (`onVisibilityChanged`, `onWindowVisibilityChanged`). No timers, no polling, no threads.
- Reduced motion: when `!ValueAnimator.areAnimatorsEnabled()` draw the static frame the mock's `.rm` rules show (content and state stay,
  only movement stops). Check this in `start()` and again whenever it restarts.
- Provide `start()`, `stop()` public methods and a `setContentDescription` friendly text (accessibility).
- Minimum touch size is not needed (not interactive), but loaders must size themselves with `onMeasure` (wrap_content works; honour exact sizes).
- Put every piece of testable logic (phase math, easing, formatting, state machines, geometry fractions) in an Android-free class named
  `<Name>Math.java` (no `android.*` imports) and test it in `test/<Name>MathTest.java` in the repo's plain-main style (copy the `check(...)`
  pattern from an existing test such as `test/MotionTest.java`). Tests are only for real logic.
- Do not use adb or the car. Do not push. Commit on your branch when done.

## Checks before reporting

1. Compile your Android classes against the platform and your pure classes + tests with plain javac (do not edit build.sh):
   look at build.sh for the `javac` line that compiles `app/src/main/java` against `$PLATFORM`, and the way tests are compiled and run.
   Run your own `java -cp ... com.ex5.devtool.<Name>MathTest` and show PASS lines.
2. Run `export TMPDIR="$LOCALAPPDATA/hermes/cache/scratch"; timeout 560 bash build.sh` once at the end: it must end rc=0 with no FAIL
   (it compiles every file in app/src/main/java, so your classes are compiled with the app). Use your own worktree only; its `out/` is yours.
3. Commit: `git add -A app test && git commit -m "Loaders: <names>"`. Say the commit hash.

## Final answer (English, short)

Commit hash, files created, public API of each class (constructor + methods, one line each), what you could not match from the mock and why,
and plainly: it was not seen on a screen. Do not claim smoothness; say it was not measured.

## Who builds what (do not touch another agent's files)

- A: `LoadSpinner` (mock 1 ring, mock 4 dots, the dots variant also usable inline in a button: wrap_content ~48 dp) and
  `LoadTiming` (pure: 8 s rule `SLOW_AFTER_MS = 8000`, `isSlow(elapsedMs)`, helper that says whether a send may be retried:
  read-only loads yes, state-changing sends never) + `LoadTimingTest`.
- B: `LoadSkeleton` (mock 2: list rows shimmer, `setRows(n)`; mock 5: value placeholder chip with shimmer, `LoadSkeleton.chip(ctx,...)`;
  a shared shimmer sweep drawn with a gradient shader translated by phase).
- C: `LoadLine` (mock 3: 3 dp indeterminate top line, two sweeping segments) and `LoadTrace` (mock 6: graph frame with grid, a pre-computed
  trace polyline that draws itself left to right with a glowing head dot, then fades; polyline generator is pure and deterministic).
- D: `LoadRadar` (mock 7: scope with rings, sweeping conic gradient, expanding pulse, centre icon frame; icons drawn as Paths: USB flash drive,
  PC monitor, Wi-Fi, phone; `setIcon(Kind)` for one fixed icon, `cycle(true)` to rotate through them every sweep; tint green for USB and blue for the
  others) and `LoadCountdown` (mock 9: progress ring + elapsed `m:ss` in the middle, `setLimitMs(long)`; real time, not accelerated; pure
  formatting in `LoadCountdownMath`).
- E: `LoadSteps` (mock 8: vertical checklist, `setSteps(String...)`, `setState(index, PENDING|ACTIVE|DONE)`, active step shows a small spinning arc,
  done shows a green check; state logic pure) and `LoadCursor` (mock 10: monospace lines revealed one by one with `addLine(String ok/plain)`,
  blinking caret, a pulsing "Live" dot line).
