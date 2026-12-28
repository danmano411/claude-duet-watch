# What Duet shows, by kind of reply

Read off Claude Duet in December 2026. This is its layout, not an API, and it can change.

"Notification" is what arrives when Duet is closed, the usual case. "Screen" is what the accessibility service sees with Duet open.

| Kind of reply | Notification | Screen |
|---|---|---|
| Short message | Whole, up to about 170 characters | Full text, exact line breaks |
| Long message | The first sentences that fit, or "New message" if none ends in time. Nothing follows. If Duet was on screen seconds before, the full text replaces it (up to 1,024 characters) | Full text |
| Several messages in a row | Each whole, in order, with its own time | One row or group of rows each |
| Line breaks | Joined with " · " | Kept |
| Markdown symbols | Never | Never |
| Heading | Plain text | Text marked as a heading |
| Bullet list | Items without bullets | A separate "•" node left of each item |
| Numbered list | "1. " kept | A separate number node left of each item |
| Code block | Dropped | A "Plain text" header, a copy button, then the code |
| Table | "City, High, Low · Atlanta, 12, 3" | A "Table" header, a copy button, then one node per cell |
| Named link | The name only, no URL | The name only, no URL |
| Bare URL | Kept | Kept |
| Card | One sentence | A row described "Made by Claude": a heading, then labels beside values |
| Choices | One sentence | Not measured |
| Draft or file | Only the sentence around it | Not measured |
| Slow answer | An ongoing "Working on it" notification with no text, replaced by the answer | The reply so far. Above it the name of the task and "Working", under a button. Below it a row on what Duet is doing ("Searching your email, 1 min") that has a description and no text |
| The user's message | Not measured | A row described "You: ..." with the whole message |

Also on the screen:

- A reply with a heading, list, code or table is several list rows drawn as one bubble.
- Two such replies in a row are drawn as ONE bubble.
- A plain bubble has a node at its own left edge. The rows of a rich reply start at the text edge.
- A word joiner sits before the last word, and isolate characters surround names.
- "Show more" is a button and "Seen" a read receipt, neither is message text.
- A "New replies" divider can sit inside one reply. It has a description and no text.
