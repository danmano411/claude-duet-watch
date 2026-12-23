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

A chip opens the day as a timeline. The schedule lines of one answer are its days, a swipe apart; a day too long for one line is several lines with the same date. An end before its start is on the next day. Times are drawn as written, whatever the watch's own time zone.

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
