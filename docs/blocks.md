# Blocks

A block is one line in one of Duet's messages that the watch draws instead of showing as text:

    [[<kind> <head>: <item> | <item> | ...]]

The head is optional: without one, the colon follows the kind. A block stays on one line and, to reach the watch whole through Duet's notification, under 160 characters.

A line that cannot be drawn (an unknown kind, a malformed body, no closing `]]`, a line break inside) stays ordinary text, so nothing is hidden without being shown. Only Claude's messages are read this way. Speech and the tile say a short label where a block stood.

## chips

One to three answers to tap, each at most 25 characters. No head.

    [[chips: Tuesday | Thursday | Neither]]

A tap sends the label to Duet. Chips can be tapped only while their answer is the last thing in the conversation, and not once Duet has written again more than 10 minutes later. A message never has more than three.

Duet writes the label and can act for you, so a label that could read as permission ("Yes", "Send it", "Turn it off", "ok" and the like, anything with a letter that is not a Latin one, or only emoji) is never offered as a tap. One "Open on phone" chip stands in its place.
