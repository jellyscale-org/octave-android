---
name: walking-tv-journeys
description: Use when building, changing or reviewing anything on the Android TV app that a viewer watches change over time - focus, the side menu, loading, empty or failed states, opening or leaving a screen, Back, the player's controls - or when a design rule says where focus rests or when something opens, closes or moves.
---

# Walking TV journeys

## Why

Each rule can be right and the result wrong. Two sound rules, built exactly as written, can make something open and shut by itself. Most of our checks read the settled state: a screenshot, the focus gate once focus stops changing, a test after it waits for idle. A viewer watches the frames in between. So before you build, and again when you review, play the journey forward in time and judge it as the person holding the remote.

Nothing here replaces `AGENTS.md`, `DESIGN.md` or the approved design. This is one operation you must do, and one place you must stop.

## When it applies

Use this walk when changing focus transitions, navigation, the side menu, overlays, player controls, or loading, empty, and failed choreography that a viewer watches change over time.

Skip it for pure playback logic, domain rules, server-response parsing, or single-control text and state tweaks already verified by plain JVM or Compose unit tests; those changes need neither a journey table nor an emulator recording.

## The walk

Do all seven steps for every journey your change touches. Write the table down; a walk done in your head does not count.

### 1. Name the journeys

List every way a viewer reaches the thing you are changing. Always include:

- a cold start, with the app not running;
- opening the page itself, and coming back to it from the player;
- each way in: Select on the menu, Right from the menu, Back from a deeper screen, Try again after a failure;
- each answer the server can give: before the loading wait ends, after it, never, failed, empty.

### 2. Collect every rule that touches each element

For each thing on the screen that has a state (where focus is, the menu open or closed, where the content stands, what is drawn), list every rule that sets it:

- the approved design: the TV platform page, the component it names, and every decision either one cites;
- `DESIGN.md`;
- the code that already sets it. Search for who writes the state and who reads it, for example who requests focus and who reacts to `hasFocus`.

Quote each rule with its file and line. You are looking for two rules that set the same state from different causes.

### 3. Play them forward in time

Fill one table per journey, one row per moment. A moment is: the first frame, the end of each wait or animation, each answer arriving, each key press. Give every key press its own row; never merge two. Add a row for a key pressed in the very frame content arrives, and follow each wait to every way it can end.

| Moment | Key pressed (or none) | Focus is on | Everything that opens, closes, moves, appears, goes, or changes shade or color | Rule that causes it |
|---|---|---|---|---|

Fill the "key pressed" cell first, honestly. Most rows of a loading journey say **none**. For a row with a key press, list everything that changes, not only what the key was for.

### 4. Judge it as the viewer

Stop if any of these is true:

- A row says **none** under the key, and anything opens, closes, slides or changes focus. Content appearing in the place already held for it is the one exception.
- A plain focus move changes anything beyond the ring and lift on the two items involved and the scroll that keeps the focused item in view: a shade, a color, a size, a panel, a timer that restarts.
- Something opens and then closes, or moves and moves back, within one journey, without a key press for each.
- At any moment focus is on nothing, or on something that is not drawn.
- Something is shown for well under a second and then replaced.
- The same journey ends differently depending on how fast the answer came.
- A key press does nothing the viewer can see, with nothing on screen to say why.
- A test has to add or subtract a movement to show that nothing moved.

### 5. Stop and raise it

When a flag is raised by the rules themselves, not by a bug in your code:

1. Do not build it, and do not design the cure.
2. Take it to the Product Designer: the table, the rules that combine (quoted), and the row where it goes wrong.
3. Carry on with whatever does not depend on the answer.

When the design already names the movement and says why it accepts it, note that in the pull request and continue. When the flag is a bug or a mismatch with the design, fix it.

### 6. Prove the in-between

Cover the journey with a test that looks between the key presses, not only at the end. See [references/transition-tests.md](references/transition-tests.md).

### 7. Show it

- Put the table in the pull request.
- Reviewing: do your own walk from the diff before you read the author's table, then compare.
- For structural navigation, focus-flow, or multi-step visual choreography changes, record each changed journey from a cold start on your own emulator, step through it frame by frame, and link it from the pull request. Minor UI or player changes do not need a WebM recording. See [references/transition-tests.md](references/transition-tests.md).
- Check the focus ring on the first and last item of every row, not only the first.
- Look at every still yourself before you measure or publish it. One labeled "arrived" may still show the loading screen.

## Worked example

Three rules, each reasonable alone. They are an example, not today's design: a loading screen now keeps the menu closed, with focus on a placeholder.

- While a screen loads, focus rests on that screen's row in the menu, so the viewer can always leave.
- The menu opens whenever focus is in it, and pushes the screen aside.
- When the content is ready, focus moves into it.

Journey: cold start, straight to Home.

| Moment | Key pressed | Focus is on | What opens, closes, moves | Rule |
|---|---|---|---|---|
| First frame | none | Home's row in the menu | The menu opens; the screen stands pushed aside | First and second |
| Answer arrives | none | Home's Play | The menu closes; the whole screen slides back | Third and second |

Two rows say **none** and something moves in both, and the menu opens then shuts by itself. Stop at step 5. Built as written, this passes a focus check (focus ends on Play), a screenshot (Home looks right) and a test that waits for idle.

## Excuses

| Thought | Answer |
|---|---|
| "It is built exactly as designed." | The design can be wrong in combination. Raising it is the job. |
| "The focus gate passes." | The gate checks that a move did not lose focus, then judges it once settled. It cannot see what opened on the way. |
| "The tests pass." | A test can hold a fault in place, and a test that watches every frame proves only what its author asserted, on a simulated TV. |
| "The key was pressed, so the viewer asked for it." | They asked for focus to move. Everything else that changed, they watched happen. |
| "It is only a fifth of a second." | The viewer sees it on every launch. |
| "The rule is not mine to question." | Not yours to change. Yours to raise. |
| "I walked it in my head." | Write the table. The fault lives in the row you skipped. |

## Platform facts

When a row depends on what Android TV or Compose does, look it up in the current Android documentation or the library's source; do not recall it.
