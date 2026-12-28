# Blocks

A block is one line in one of Duet's messages that the watch draws instead of showing as text:

    [[<kind> <head>: <item> | <item> | ...]]

The head is optional: without one, the colon follows the kind. A block stays on one line and, to reach the watch whole through Duet's notification, under 160 characters.

A line that cannot be drawn (an unknown kind, a malformed body, no closing `]]`, a line break inside) stays ordinary text, so nothing is hidden without being shown. Only Claude's messages are read this way. Speech and the tile say a short label where a block stood.

## chips

One to three answers to tap, each at most 25 characters. No head.

    [[chips: Tuesday | Thursday | Neither]]

A tap sends the label to Duet. Chips can be tapped only while their answer is the last thing in the conversation, and not once Duet has written again more than 10 minutes later. A message never has more than three.

Duet writes the label and can act for you, so a label that could read as permission or an order ("Yes", "Send it", "Turn it off", "ok" and the like, anything with a letter other than a to z once its accent is off, or only emoji) is not offered as a tap. One "Open on phone" chip stands in its place. This is a list of English words and a few rules, so it catches the common ways to say yes, not every one. The note to Duet is the other half: it says never to ask for a go-ahead on the watch.

## schedule

The events of one day. The head is the date and its offset from UTC; an item is the start, the end, the title and, after the last ` @ `, the place.

    [[schedule 2026-12-28 -05:00: 09:30-10:45 CS 2110 @ Room 4 | 14:00-15:00 Review]]

A chip opens the day as a timeline. The schedule lines of one answer are its days, a swipe apart; a day too long for one line is several lines with the same date. An end before its start is on the next day. Times are drawn as written, whatever the watch's own time zone. The tile shows the event on now or next from Duet's newest answer, and a tap on it opens that day.

## card

A title over one to four rows of `label = value`.

    [[card Flight DL123: Gate = B12 | Seat = 14C]]

A card of Duet's own, read off its screen, is kept in this form too, unless its text would break it (`|`, ` = `, `]]`).

## progress

How far something is: a value out of a maximum above 0. A value outside that range is drawn as the nearest end.

    [[progress Reading goal: 12 / 30]]

## countdown

A moment to count down to, as a date, a time and the offset from UTC. The offset is required.

    [[countdown Boarding: 2026-12-28T09:30-05:00]]

The soonest countdown still ahead is also shown by the countdown complication.

## route

The legs of a flight or train journey. The head is the carrier and can be left out; an item is the place and time of departure, `>`, then the place and time of arrival. Each time is a date, a time and the offset from UTC at that place, and is shown as the wall time there.

    [[route DL123: ATL 2026-12-28T09:30-05:00 > JFK 2026-12-28T11:45-05:00]]

A time on a later date than the departure's has "+1" beside it. While a departure is ahead the screen says how long until it. The legs of one answer are drawn together, by departure. A leg that arrives before it leaves makes the line stay text.

## places

Places to visit. The head names the day; an item is the name, `@`, the latitude and longitude, and a time if there is one.

    [[places Day 1: High Museum @ 33.7901,-84.3856 10:00 | Ponce City Market @ 33.7726,-84.3655]]

A tap on a place opens it in the map on the phone. The lines of one answer with the same head are one day. Coordinates that are not on the globe make the line stay text.

## table

Two to five columns and up to 20 rows. The head is the column headers, an item is a row; `;` separates the cells.

    [[table City; High; Low: Atlanta; 12; 3 | Boston; 2; -4]]

A chip opens the table a row per screen, or as a list when it has two columns. Table lines of one answer with the same header are one table. A missing cell is drawn as a dash, and only the first header may be empty.

A table Duet draws itself, read off its screen, is kept in this form too, unless its cells would break it (`;`, `|`, `]]`).

## graph

Up to 20 boxes and the arrows between them. No head. An item is one arrow, `from > to`, and after ` = ` its label; the boxes are the names.

    [[graph: Start > Check logs | Check logs > Restart = fails | Check logs > Done = works]]

A chip opens the graph, drawn from the top down: a drag moves it, the bezel zooms, a double tap shows all of it. The graph lines of one answer are one graph; the same name is the same box.

## space

Shapes at places of their own, flat or in 3D, for what no other kind can show: a floor plan, a molecule, a solid to turn around. The head is `2d` or `3d`; an item is one shape.

    [[space 2d: box 0,0>4,3 blue = Kitchen | box 4,0>7,3 green = Bath | dot 3.5,2.5 r0.3 red | line 0,4>7,4 w0.1 = 7 m]]
    [[space 3d: sphere 0,0,0 r0.8 red = O | sphere 1,0,0.8 r0.5 | sphere -1,0,0.8 r0.5 | line -1,0,0.8>0,0,0>1,0,0.8 w0.2 gray]]

x goes right and y up. In 3D, y goes away from you and z up. Two numbers for a point in 2D, three in 3D.

| Shape | Where | How big |
|---|---|---|
| `box` | its middle, or two opposite corners `0,0>4,3` | with a middle: its sides, `2x1` or `2x1x1`, or `2` for all of them; 1 each without |
| `sphere`, in 2D `dot` | its middle | `r0.5`, its radius, which is also what it has without one |
| `ring` | its middle; in 3D it lies flat | `r0.5` |
| `line` | two or more points, `0,0>3,1>3,4` | |

After these, in any order: a color, `hollow` for an outline, `w0.1` for how thick a line or an outline is, and last ` = ` and a label. The colors are white (what a shape has without one), gray, black, red, orange, yellow, green, teal, blue, purple, pink and brown. The watch has its own shade of each. Any other word makes the line stay text.

A chip opens the scene. Flat, it moves and zooms like a graph. In 3D a drag turns it, the bezel zooms and a double tap goes back to the first view. In 3D the label of something that is behind another is gray. A label with no room is left out until there is some; TalkBack reads them all.

## pixels

A small picture, up to 32 by 32. The head is the width and height and a color; an item is a row, from the top.

    [[pixels 8x8 red: 1.2#2.2# | 8# | 8# | 1.6# | 2.4# | 3.2#]]
    [[pixels 8x4 yellow b=blue: 2.4# | 1.#2b2# | 8# | 2.4#]]

`2.4#` is two empty cells and four filled ones. `#` has the color of the head, and a letter the color it is given there, as in `b=blue`. Empty cells at the end of a row, and empty rows at the end, can be left out; a whole empty row before others is `.`. A row that is too long makes the line stay text.

A picture too long for one line goes on in another with the same size, which says where: `[[pixels 16x16 row9 red: ...]]` begins at the ninth row.

## voxels

The same in 3D: layers of cells, each seen from above, `z0` the lowest. `z0-2` puts the same rows in three layers.

    [[voxels 8x8 z0-1 brown g=green: . | . | . | 3.2# | 3.2# | z2-3 | . | 2.4g | 1.6g | 1.6g | 1.6g | 1.6g | 2.4g]]

An item `z2` begins another layer in the same line. The first row is the back of a layer. A chip opens it like a 3D scene, and holding a finger on it makes the bezel take off a layer at a time.

## A scene over several lines

The `space`, `pixels` and `voxels` lines of one answer are one scene. A grid has its lower left corner at 0,0 (and its lowest layer at 0), one unit per cell, so a shape or a label can stand on it.

Number the lines, and the watch can say when some did not come:

    [[voxels 8x8 1/2 z0-3 red: 8# | 8# | 8# | 8# | 8# | 8# | 8# | 8#]]
    [[space 3d 2/2: sphere 4,4,5 r1 yellow = Lamp]]

Lines that do not agree are scenes of their own: 2D and 3D, grids of two sizes, two counts of parts, or a part number that was there already, as when a second picture begins at `1/2`. So is a line without a number that fills cells already filled: number the lines of a picture that paint over each other.

A scene has at most 200 shapes, each stretch of a line counting as one, and 4,096 cells. No number is beyond 999. A line past that stays text, and one that would take its scene past it begins another.
