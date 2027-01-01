# Design guide

How the dashboard looks, and what every widget and detail view follows. The values are in [Theme.kt](../app/src/main/kotlin/net/ruippeixotog/metaportalhome/ui/Theme.kt), and the shared controls in [Parts.kt](../app/src/main/kotlin/net/ruippeixotog/metaportalhome/ui/Parts.kt).

The Portal is read from across a room and pressed at arm's length. Text is large, controls are round and large, and colour always means something.

## Rules the build checks

Files in `ui/` don't write colours or corners as numbers. They take them from `LocalPalette`, `Type` and `Shapes`. The `checkDesign` task fails the build otherwise. Only `Theme.kt` and drawings (`WeatherArt.kt`, `LineArt.kt` and `backgrounds/`) are exempt.

When a design needs a new value, add it to `Theme.kt` for both palettes, and describe it here.

## Surfaces

| Colour | Use |
| --- | --- |
| `background` | Behind everything, where there is no picture |
| `card` | What holds content: a widget's `Card`, where the picture shows faintly through, and the sheet of a detail view, which is opaque |
| `panel` | What floats over cards without dimming them, such as the assistant |
| `raised` | Whatever sits on one of those: buttons, badges, fields, blocks and highlighted rows |
| `track` | The empty part of something that fills up: progress, dials, toggles and charts |

`raised` is a translucent shade. It shows up equally on a card, a sheet and the panel, in both themes. Use it as it is, since changing its alpha turns it into solid ink. Put it on a surface, not straight on the picture.

## Text and accents

| Colour | Use |
| --- | --- |
| `ink` | Names, values, and icons that can be pressed |
| `soft` | Details, units, hints, and icons that only show something |
| `DarkInk` | Text and icons on any accent, in both themes |
| `amber` | On, warm, medium, listening, the field being typed in, and the main action |
| `blue` | A TV that is on or chosen, cool, water, speaking, and people seen |
| `good` | Done, connected, cheap, rising, energy used, and music |
| `bad` | Failed, expensive and falling |
| `purple` | Prices below zero |

Lines of public transport have their own colours, which mean nothing else. They come only from `LineBadge` and `Modifier.lineColor`.

An accent shows a state or a kind of reading. Among buttons, only the main action has one. A device that is off has no accent. Say what is wrong in words too, as colour alone is easy to miss.

## Controls

Every button takes its colours from a `Look`:

| Look | Colours | Use |
| --- | --- | --- |
| `RAISED` | `ink` on `raised` | Any button. This is the default choice |
| `STRONG` | `background` on `ink` | The chosen one of several, a round button for something that is on, such as shuffle, the step to take next, and play or pause |
| `MAIN` | `DarkInk` on `amber` | The one main action of a view, such as **Start** or **Yes** |
| `BARE` | `soft`, with nothing behind | What is seldom needed: the bottom bar, a widget's own settings, or clearing a choice |

| Part | Use |
| --- | --- |
| `IconButton` | A round button with an icon. 48 to 56 dp in a widget, down to 36 dp where there is no room for more, and up to 84 dp in a detail view. Close buttons are 56 dp and `RAISED` |
| `PlayButton` | Play and pause, for music, videos and TVs alike. Previous and next beside it are `RAISED` |
| `ActionButton` | A large button with words, in a detail view or the assistant. At most one is `main`, and it comes first |
| `Pill` | One of a few choices, or a small action with words |
| `Badge` | The icon of a widget, which shows whether it is on. Its icon is `soft` when off. It is pressable only where it switches the widget's own light |
| `Toggle` | On and off. `amber` when on |
| `Field` | A line of text to type. A `STRONG` button next to it does the same as the keyboard's Done |
| `SearchField` | A `Field` for what to look for, with that button |
| `DeviceRow` | One of the speakers or screens to play on |
| `Volume` | The volume of a speaker or a screen, with buttons for small steps |
| `Seek` | How far something is, to move through it, with buttons for 10 seconds |
| `Progress` | How far something is, where there is no room or no way to move through it |
| `Slider` | An amount. `onDrag` follows the finger. `steps` makes it stop only at some values |

A button that can't be used yet stays in its place, faded, with `enabled = false`.

Everything that can be pressed uses `Modifier.press`, which gives way under the finger. Smaller things give way more. Give each icon a label for screen readers.

## Text

| Style | Use |
| --- | --- |
| `Type.huge` | The clock |
| `Type.display`, `Type.number` | The reading a widget is for |
| `Type.heading` | The title of a detail view |
| `Type.subheading` | What a detail view is about, such as the song playing |
| `Type.title` | The name of a widget, and words on large buttons |
| `Type.body` | What is under a name, and most text |
| `Type.label` | Labels over controls, words on pills, and secondary details |
| `Type.small` | The axes of charts, and credits |

Draw text with `Words`. In a widget, give it `least` so that it shrinks before it is cut off. Other sizes, through `type()`, are for text fitted to its space, such as a dense row or the idle clock. Don't go under 11 sp.

Write in sentence case, without a full stop after a single sentence. Say what happened and what to do next, as in "Can’t be reached, trying again".

## Shapes and space

| Shape | Use |
| --- | --- |
| `Shapes.sheet` | Detail views and the assistant |
| `Shapes.card` | Widgets |
| `Shapes.block` | Sliders, tabs and blocks of text inside a sheet |
| `Shapes.row` | Rows, fields and columns |
| `Shapes.small` | Small boxes, such as an event in the week |
| `Shapes.tag` | The badges of public transport lines |
| `Shapes.picture(size)` | Covers and pictures from devices |
| `CircleShape` | Buttons, badges, pills, dots and bars |

Something inside another has a smaller shape than what holds it.

A `Card` has 20 dp of padding, and a sheet has 36 dp. Leave 8 to 12 dp between controls, and 20 dp or more between groups.

## A widget

- Start from a `Card`. Pressing it opens the detail view, or runs the widget's only action. The clock has no card, as it only shows the time.
- Use `Tile` and `TileWords` when it shows one device: the badge at the top left, a control at the top right, the name and how it is at the bottom.
- Fit any size the layout gives. Leave things out when there is no room, and never let them overlap.
- Show `—` for a value that isn't known, and say when a device can't be reached.

## A detail view

- Start with `Heading`: the name, then how it is now. It leaves room for the close button.
- Put the switch at the end of the heading, when there is one. A choice that has to be saved has its **Save** there.
- Put a `Type.label` in `soft` over each group of controls.

## Check it

Look at each change in both themes with **Settings → Appearance → Time of day**, over the Home page's picture and in the detail view. A button should stand out as clearly on a widget as the close button does on a sheet.
