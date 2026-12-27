# Wally's look

The rules behind every screen. They are adapted for a phone app from [Taste Skill](https://github.com/leonxlnx/taste-skill) (MIT), which is written for websites. The code is in [`Theme.kt`](../app/src/main/kotlin/io/github/sayururehan/wally/ui/Theme.kt) and [`Kit.kt`](../app/src/main/kotlin/io/github/sayururehan/wally/ui/Kit.kt).

## Colour

- Screens are neutral. There is one accent, a deep green, for the main button, links, switches and the one bar in a chart that the text is about. Everything else is ink or grey.
- A selection is filled with ink, so it stands out from the accent.
- Amber means "worth checking" and red means "over the limit". Both always come with an icon or words.
- Dark has its own values. Panels are at least 1.3 times brighter than the page behind them. Text is at least 4.5:1 and chart bars at least 3:1 in both themes.

## Type

- Hanken Grotesk, in three weights. Its digits all have the same width, so amounts line up.
- One size per role: 44 for the figure that matters, 28 for a screen's title, 18 for a section, 16 for text, 14 for notes, 13 for labels. Nothing is smaller.
- Sentence case. No capitals for decoration.

## Space and shape

- Gaps are 4, 8, 12, 16 or 24, with 20 at the edge of the screen.
- Corners are 16 on panels, 12 on buttons, chips and fields, 8 on small parts.
- Rows are set apart by space, not lines. A panel never sits inside another panel.
- Anything you can tap is at least 40 high, and rows at least 52.

## Icons

- One set, Lucide, at one stroke width, in one colour. A category keeps its icon everywhere.

## Behaviour

- One main button in a view.
- Say what changed, and offer Undo instead of asking "are you sure?". Ask first only if the change can't be undone, or if typed text would be lost.
- Filters accept several choices. An empty choice means everything, and the filter says in words what is chosen, such as "All except Transfers".
- Coming back to a list returns to the same place in it, with the same filters.
- Charts start at zero and say their point as a figure above. The value of any bar is one tap away.
- An empty screen says what will appear there and how.
- Words are plain. A button names its action.
