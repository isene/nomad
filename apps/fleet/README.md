# fleet

A buzz on the phone when a Claude Code session on the laptop finishes. The
phone twin of [fleet](https://github.com/isene/fleet).

- Three switches: "ETA work done" (work that was given an ETA has ended),
  "Every finished turn" (any answer a session finishes) and "Messages for
  the phone" (a laptop session wrote to the phone).
- One notice per session, replaced by its next one. A session that finishes
  twice within a minute buzzes once.
- The notice says which session, the first line of its answer, and the line
  that gave the ETA. A tap opens that session's answer.
- A session held by a permission dialog for a few seconds gets a green
  notice, "waits for your yes", with what it wants to run. It buzzes with
  either of the first two switches on, even over that session's last notice.
  The list and the session's answer screen show what it waits for.
- Above the list: the week's share of the Claude limit, as the laptop's
  fleet header shows it and in its colours (green, then yellow from 50%,
  red from 80%), and when it resets.
- ⋮ beside the title opens About, with the version.
- A message for the phone gets a red notice with its first line. It buzzes
  when another message comes and goes once they are read. A tap opens the
  Claude app with "Check" typed in.
- The laptop fleet's session list: each session's state in fleet's
  colours (a clock time, `13:55`, for one that has given an ETA: amber,
  green when it also has an open item for you, red once the time has
  passed), bold only when it is your move, the count of its open items, and fleet's » after a
  session it wakes by itself. Sessions that are working or wait for you
  also show workspace, context size, model and the start of their last
  answer (your prompt while they work); the rest take one line. It is
  asked for only while the screen shows.
- Tap a session for its last answer in full, drawn as HyperList with
  the laptop's colours. Hold a word in it to select and copy text. Each open item has Y, N, Rec (sent as
  "as recommended"), Info and Done, with a line for words to go with it; Info
  sends the words alone ("3: the key is in the drawer"). A box below
  takes words of your own.
  Send goes out as one message, as you would type it ("3 yes", "5 no:
  not today"). The items it answers leave the screen at once, and fleet on
  the laptop deletes them, so they do not come back. A line you type, such
  as "2 yes", answers item 2 the same way. Info ("2: why?") leaves it open.
- A session held by a permission dialog shows Allow and Deny, in the list
  and on its answer screen. Allow first shows the whole call; Deny goes at
  once. fleet on the laptop presses the key only while that call still
  waits. With several calls waiting there are no buttons.
- A failed or recovered server check (kind "alert" from the fleet server)
  buzzes with a red notice, whatever the switches say, and shows its line
  as it is. When the fleet server itself gives no answer for ten minutes
  while the phone has a working network, a notice says so once, and once
  more when it answers again.
- Drop beside an item takes it off the list without waking the session,
  for one you answered on the laptop.
- Run beside an item with a command in it (`` `! /tmp/deploy.sh` ``) asks
  "Run on the laptop: /tmp/deploy.sh?" and sends "! /tmp/deploy.sh" to the
  session. The laptop runs it only while it is one of that session's open
  items.
- Each session's row shows the model it runs.
- Earlier at the top of an answer shows the session's ten answers before
  it, newest first, each with its time. Last goes back.
- Hold a session to write it a message. fleet on the laptop wakes the
  session with it once the session waits at its prompt.
- Hold a session that is off to open it: fleet on the laptop opens it in
  deck and hands it your message (fleet 0.3.119 or later).
- What you sent shows at once under the answer it follows, in blue after
  "›", the way deck shows a prompt. It stays until the session's answer
  comes.
- A line above the list says whether the laptop is online, or since when
  it is offline. A red line about the relay server means the phone does
  not reach it. The dot before a session is green when a message reaches
  it now, grey for a closed session and red with the laptop offline.
- Under a session, a line follows your last message to it: on the
  server, on the laptop, or picked up by the session.
- Paste the address of your fleet connector once. It stays on the phone, and
  the app keeps no backup of it.
- With all switches off nothing runs. With one on, the app keeps one request
  open to the fleet server, screen on or off: about 45 short radio wakes an
  hour. It asks once to be left out of Android's battery saving, or Android
  delays the requests while the screen is off.
- Android shows a quiet "Listening" notice while the app asks. To hide it, turn
  the "Listening" category off in the app's notification settings, then switch
  a switch off and on. The buzzes have their own category and still ring.
- On a network fault it waits 30 seconds, then twice as long each time, up to
  10 minutes, or until the phone has a network again.
- At start it asks once if a newer version is out, and offers "Update to x.y" when one is.
- No Rust core.
