# Seeing the in-between

Two ways to look at what happens between key presses. Always write the frame test for a transition or choreography change; add a cold-start emulator recording for structural navigation, focus-flow, or multi-step visual choreography changes.

## A test that steps the clock

Compose tests advance time by themselves until the screen is idle, which skips straight past the frames a viewer watches. Stop the clock and step it:

- `mainClock.autoAdvance = false` stops the clock; `mainClock.advanceTimeByFrame()` moves one frame; `mainClock.advanceTimeBy(milliseconds)` moves a set time. With the clock stopped, `waitForIdle()` waits only for idling resources. Source: [Synchronize your tests](https://developer.android.com/develop/ui/compose/testing/synchronization).
- The app's tests already do this. Before writing your own, read these in `app-tv/src/test/kotlin/dev/octave/tv/` and use their helpers: `OpeningJourneysTest.kt` (whole journeys), `FrameWatch.kt` (`pressUndrawn` for a press, `watch` for the frames that follow, and checks that hold across them), and `HomeQuickPresses.kt` (presses with nothing drawn between them).
- Reuse the shared configurable test `Application` and JUnit rule (with controllable fakes or latches for late server answers) instead of adding new `Application` subclasses per test.

The shape of a transition test, in words:

1. Stop the clock.
2. Start the journey from its first moment (launch, or the key press that begins it), with the answer set to arrive late.
3. Step one frame at a time past the loading wait, past the answer, and past the longest animation.
4. At every frame, read the state the viewer sees: which element has focus, whether the menu is open, where the content's left edge stands.
5. Assert what must hold at **every** frame, not only the last: for a journey with no key press, the menu's state and the content's position never change, and focus is always on something drawn.
6. Start the clock again.

Rules for these tests:

- Assert behavior a viewer sees (what has focus, what is open, what moved). Never assert colors, sizes of type or pixels of a screenshot.
- Run each answer the server can give: quick, slow, failed, empty.
- When a test needs to add or subtract a movement to make its assertion true, the movement is the finding. Stop and go back to the walk.
- Do not put `Thread.sleep` inside frame-stepping loops (such as `FrameWatch`). Drive timing with `mainClock`, test coroutine dispatchers, or explicit synchronization barriers (latches or signals) instead.
- Run once more with reduced motion: the end state must be the same, reached at once.
- A passing frame test is not proof for a TV. It checks what you thought to assert, in a simulated screen. For structural navigation, focus-flow, or multi-step visual choreography changes, pair it with the recording below.
- Before you write a test that requires something to rise, jump, open or restart after a key press, walk that row: you may be about to hold a fault in place.

Focus tests in Compose press keys with `performKeyInput { pressKey(…) }` and check with `assertIsFocused()`; the platform's own examples check end states only. Source: [Test focus behavior](https://developer.android.com/develop/ui/compose/touch-input/focus/testing-focus).

## A recording, judged frame by frame

- On an emulator, record with the emulator's own recorder: `adb emu screenrecord start --fps 60 --bit-rate 20000000 <file>.webm`, then `adb emu screenrecord stop`. The file lands on this computer; wait until it stops growing before you read it. Without those options it records 24 frames a second at 4 Mbps, and it stops by itself after 180 seconds unless `--time-limit` says otherwise. Source: `adb emu help screenrecord start`.
- Don't use `adb shell screenrecord` there. On an API 36 Android TV emulator with host graphics it showed a change up to 2.8 s after the app had drawn it, going by `adb shell dumpsys gfxinfo <package> framestats`; the emulator's recorder did not. The cause is unverified.
- On a physical device, `adb shell screenrecord <file on the device>` records the screen and stops by itself at three minutes or at `--time-limit`. Source: [Android Debug Bridge](https://developer.android.com/tools/adb). Whether it is late there too is unverified.
- Use only your own emulator, and name its serial on every `adb` command.
- Record from a cold start: stop the app first, then launch it and walk the journey with single key presses.
- Step through the recording one frame at a time. For each frame where something changes, ask which key press caused it. "None" is a finding.
- Link the recording from the pull request beside the screenshots, stored where `AGENTS.md` says. The reviewer judges it in a fresh context.

A recording from an emulator shows order and movement. It does not show speed on a real TV: timings there are unverified until measured on a device.
