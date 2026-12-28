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
