# Design

Octave's design language is **Immersive**. Its root is `octave-docs: docs/design/`, which holds the foundations, the components, each platform's rules, the reference screens (viewable offline) and the decision log. This file adapts that root to the apps in this repository.

- **The sections "Immersive", "One family" and "Voice"** are shared. They are identical in every Octave repository and change only together with the root.
- **"This repository"** is this app's own adaptation. It may change on its own, as long as it stays within the shared rules. Record each such change in the root's decision log.

## Immersive: the picture is the room

Octave shows someone's own library of films and shows, mostly in the evening with the lights down. The artwork leads, and Octave's own interface steps back until it's needed.

- **The picture is the room.** A title's picture fills the screen behind its page and behind Home's lead. Around it, the ground takes a deep tone of that title's color. Words always sit on a scrim that keeps them readable.
- **Dark only.** There is no light appearance.
- **Fewer, larger things.** Big posters and stills, little chrome, and one obvious next step on every screen.
- **Every poster is captioned.** Its title and year sit beneath it.
- **Rose means here and now:** focus, your place in a title, the play disc, and the selected tab or filter. On the TV a chosen filter takes the text tone instead. Nothing decorative is rose.
- **Focus is a rose ring with a slight lift.** Pictures grow a little (1.08) and buttons less (1.04). Nothing else moves.
- **Type:** Geist for everything, and Geist Serif only for a title set large.
- **Icons:** Phosphor, the regular weight at rest, and the fill weight for what is current or selected and for Play and Pause. Every icon has a name.
- **Calm.** Nothing moves, plays or reorders unless the viewer asked. Honor reduced motion.

## One family, native on each device

You can tell the apps are related, but they aren't the same app.

- **Shared:** the look above, the Resume button ("Resume Storm Signal", then "Season 2, episode 4 · 38 min left, ends at 10:20 PM"), captioned posters, the single-choice watch filter (All, Not watched yet, In progress), icon-only players, the voice, and the same name and icon for each thing.
- **Each device follows its own conventions for how things work:**
  - **TV:** a slim icon rail at the left edge.
  - **Phones:** a bottom tab bar, with Filter and sort in thumb reach.
  - **Web:** a light top bar over the picture.
- **Follow the device's settings** for text size, contrast, motion and captions. Every screen works at the default text size; larger sizes are best effort.

## Voice

Like a friend who runs the film club: knows the films, speaks plainly, never fusses.

- Sentence case, no exclamation marks, no "sorry".
- Say what happened, then what happens next. Never blame the viewer.
- Buttons are verbs that keep their name.
- No machinery in the main sentence: no error codes, HTTP, tokens or codecs.
- Words that come from the server (titles, names, notes) are shown as plain text and never interpreted.
- American English.

## This repository: Octave for Android

- **Covers:** Android TV now, and Android phones and tablets later in the same build.
- **TV navigation:** a slim icon rail at the left edge (Home, Films, Shows, Search, account), in the same place on every screen. Left reaches it.
- **TV focus:** the rose ring plus a lift: pictures scale 1.08 and buttons 1.04. Nothing else moves.
- **TV layout:** a 1920×1080 canvas with 96/54 px safe margins. Rail buttons sit at x 24 by design. Text is 24 px or larger.
- **Phones:** a floating bottom tab bar, and Filter and sort in thumb reach. Targets are at least 48 dp.
- **Players:** icons only, on a scrim over the picture.
- **Tokens:** this app keeps its own generated copy of the design values in the `design` module, which follows the root's foundations.
- **Reference screens:** TV Home, the title page, Films, Search and the player, and the phone screens. They're in the root's `reference/`.
