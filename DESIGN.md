# Design

Octave is one family of apps for jellyscale: Android TV and phones, the web, iPhone and iPad, and Apple TV. Each app is its own code, built natively for its device. They share no code, only this design philosophy. Every Octave repository keeps the same copy of this file; change it in all of them together.

The full design language, with its tokens, screens and components, is in `octave-docs: docs/design/`. Each app keeps its own copy of the values it uses, in its platform's own form.

## Dark room

Octave is mostly watched in the evening, often with the lights down. Everything Octave draws stays quieter than the films and shows it lists.

- **Dark, and the title's own.** Every app is dark; there is no light appearance. Around a title, the ground takes a deep tone of that title's hue. Screens without a title sit on a neutral near-black.
- **Rose means "here and now".** Focus, your place in a film, the play disc that returns you to it, and the selected tab, filter or track. Nothing decorative is rose.
- **Focus is a rose ring, plain to see.** It surrounds what has focus. Nothing scales or slides when focus moves.
- **A title card, then quiet type.** A title set large is in Geist Serif; everything else is Geist, never lighter than Regular.
- **Large pictures, whole.** Posters, stills and cards carry nothing but the play mark; their words sit beneath or beside them. A title without pictures gets a designed type card, never a broken image.
- **Shelves.** Rows scroll sideways with no scrollbar, and a card cut at the edge shows there is more.
- **Quiet shapes.** Soft corners, no shadows. Layers separate by tone.
- **Calm.** Nothing moves, plays or reorders unless the viewer asked. Honor the device's reduced-motion setting.

## What every screen achieves

1. **One press to your place.** From opening Octave, what you were watching resumes with one press, tap or click.
2. **One obvious next step.** Every screen has one primary action, focused or most prominent when it opens.
3. **Plain words, and always a way forward.** Every refusal has an Octave sentence and an action. No screen shows a code, a status number or a technical term in its main sentence; an unknown reason gets the general sentence.
4. **Readable from the sofa and in one hand.** Text reaches 4.5:1 contrast, and focus rings and meaningful lines 3:1. No text is drawn on a picture.
5. **Untrusted words stay in their place.** Titles, notes and the server's name come from the server: shown as plain text, apart from Octave's sentences, never interpreted.

## One family, different apps

You can tell the apps are related; they are not the same app.

- **Shared:** the wordmark and icons, the dark grounds and the one rose, the type, large artwork, shelves, the rose focus ring, one name for each thing, the voice, and the accessibility, safety and untrusted-text rules.
- **Each app decides from its device's conventions:** navigation, layout, density and type scale, how focus, hover and pressed look, menus and sheets, shortcuts, and which features suit the device.
- **A thing keeps its name, icon and meaning** on every app, even where it moves.
- **Selecting a title does one thing:** in Continue watching it resumes; anywhere else it opens the title's page.
- **Convention for how things work, Dark room for how they look.**
- **Follow the device's settings** for text size, contrast, motion and captions; offer no copy of them.

## Voice

A friend who runs the film club: knows the films, speaks plainly, never fusses.

- Sentence case, always. No exclamation marks, no "sorry" or "oops".
- Say what happened, then what happens next.
- No blame: never "you entered" or "invalid".
- Buttons are verbs that keep their name.
- No machinery in main sentences: never server error, token, HTTP, API, codec or bitrate.
- Nothing tells one viewer what another watched.
- American English, spelled as Merriam-Webster gives first.
