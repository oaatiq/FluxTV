# Testing MotionTV

Thank you for testing MotionTV before it is published on Google Play. This page shows how to install
it, how to sign in with the **test account** you were given, and what to try.

MotionTV plays the TV service of a provider you already have; it comes with no channels of its own.
For this test you get a test account that works like a provider's: live channels, a programme guide,
films and series. Everything on it is openly licensed test material (test streams and the Blender
Foundation's open films).

## 1. Join the test and install MotionTV

1. Open the **test invitation link** you were sent, on your phone (or on a computer, signed in with
   the same Google account as your phone or TV).
2. Tap **Become a tester**, then **Download it on Google Play** and install **MotionTV**.
   On an Android TV or Google TV, search for MotionTV in the Play Store once you have joined.
3. Please **stay in the test for at least 14 days** and open MotionTV now and then: Google lets the
   app be published only after its testers have done so.

## 2. Your test account

You get it privately (by message or email), in one of two forms:

- a **server address, user name and password**, for example server
  `https://motiontv-test-panel.example.workers.dev`,
  user name `tester`, password `…`; or
- one **test link** that holds all three:
  `https://motiontv-test-panel.example.workers.dev/get.php?username=tester&password=…&type=m3u_plus&output=ts`

Keep it to yourself: do not post it anywhere public, and do not put it in a review.

## 3. Sign in

### On a phone or tablet

The first time, MotionTV opens a short setup (*Step 1 of 3* at the top). Later, Settings is the ⚙
button beside the channel list, and **A login** there does the same.

1. Copy the message with your test details (or the test link), open MotionTV and tap **Paste what
   your provider sent**. It says what it found (*Found your provider's sign-in*); tap **Add and
   start watching**.
2. Or tap **A user name and password** and fill in:
   - **Server address**: the server exactly as you were given it (with its port, such as
     `:8080`, if it has one).
   - **User name** and **Password**. The eye in the password box shows it, to check it.

   Then tap **Sign in**.
3. *Loading your channels*, then **All set!** with how many channels it found, and **Films** and
   **Series**.
4. TV starts on the first channel by itself after five seconds. **Watch live TV now** goes at once,
   and **Films** and **Series** go straight to those.

To fill it in on another phone instead (handy for a tablet): tap **Send it from another phone**,
scan the QR code with the other phone, paste the message on the page that opens (or tap **Server, user
name and password** to type them), and **Send to Device**. Both must be on the same Wi-Fi.

### On an Android TV or Google TV

1. Open MotionTV. The first time, it shows a QR code with three steps. (Later, hold **OK** until the
   ring around ⚙ is full and let go, or press **MENU**, or press ◀ in the channel list until you
   reach **Settings**; then **Use your phone** or **A login**.)
2. Either:
   - scan the QR code with your phone, paste the message with your test details in the box on the
     page that opens (or type them), and tap **Send to TV** (much quicker); or
   - press OK on **Use the remote instead**, choose **A user name and password**, type the server,
     user name and password with the remote, and choose **Sign in**.
3. *Loading your channels*, then **All set!**. TV starts by itself a few seconds later; **Watch live
   TV now** goes at once.

### Something went wrong?

MotionTV says why, for example *The provider did not accept this user name and password* or *The
TV could not reach the provider's server*. Check the server address (as you were given it), the user
name and the password, and that the phone or TV is on the internet. Then try again.

## 4. What to try

**The first-run setup** (new)

- [ ] From installing to the first channel playing takes under two minutes with your test details
      at hand. Tell us where you hesitated, if anywhere.
- [ ] Paste a message that holds only the user name and password: the sign-in opens with those filled
      in, and says the server address is left to type.
- [ ] Type a wrong password: it says why, with *Nothing was changed*, and what you typed is still
      there to correct.
- [ ] **More options in Settings** opens Settings; Back from Settings comes back to the setup.

Tick what works, and note what does not (see section 5).

**Live TV**

- [ ] Change channel: swipe up or down on the picture (phone), ▲ ▼ or CH+ CH− (TV). On a TV, ◀ goes
      back to the channel before, ▶ shows what is on, and typing a number shows the channel it
      leads to before it plays.
- [ ] Open the channel list: categories, search, favorites (press and hold a channel). On a phone
      the search is the **Find** chip before the categories; its **✕**, or Back, closes it.
- [ ] Phone (new): **Previous**, **Next**, the channels in the list and the category chips are easy
      to hit, and the ★ is beside the channel's name. A small phone still shows channels under them.
- [ ] Phone (new): **Previous** and **Next** say which channel they go to. After you change channel,
      **Back to …** on the picture takes you back to the one before (sideways: at the top, beside
      the clock).
- [ ] TV (new): after you change channel, the banner at the bottom says which channel ◀ goes back
      to.
- [ ] The programme guide: what is on now and next under the channel.
- [ ] Settings → Playlists: under your test account, *Xtream login* with its channels, and *Active
      until* a date (or *Active, no end date*).
- [ ] Settings → Playlists → your test account: it shows the server and user name (never the
      password) and says *Subscription active* (until a date, or *with no end date*).
- [ ] Phone: press **Back** on the picture (it shrinks to a small player), **Home** with a channel
      playing (it keeps playing in a small window), and turn the phone sideways.
- [ ] In the category **Test cases**: *Missing channel (404)* and *Refused channel (403)* should say
      the channel is unavailable, calmly, without freezing the app.

**Which channel MotionTV opens on** (new)

- [ ] **Settings → Preferences → Opens on** (TV: ◀ ▶) or **When MotionTV opens** (phone): choose
      **A chosen channel**. It takes the channel on now. **OK** on the TV (**Change** on a phone)
      opens the list to choose another; on a TV, typing a channel number goes to it.
- [ ] Watch another channel, then open MotionTV again: from its icon after going Home, after turning
      the TV off and on with the remote, or after closing MotionTV. It opens on the chosen channel.
      Coming back from Settings or from the recent apps keeps the channel you were watching.
- [ ] Back on **Last channel**, it opens on the last channel watched, as before.
- [ ] TV: open **Settings**, then turn the TV off with the remote and on again. A channel plays
      (the one **Opens on** says), not Settings.

**Channel names** (new in 1.2.5)

- [ ] A label the provider puts before names (*|FR|*, *AR:*, *ARAB|*) shows as a small badge before
      the name, in the list, the category chips and the channel playing; inside a category that
      already says it (*FR* under *FRANCE*), it is left out.
- [ ] Names written all in capitals read in ordinary ones (*Pop Masrahiyat*), with initials and
      codes kept (*MBC*, *HD*, *2M*). **Settings → Preferences → Tidy capitals** turns it off and on.
- [ ] Phone: a long name goes on to a second line in the list rather than being cut; the channel
      playing's name, above the list, is the largest text. Nothing in the list slides.
- [ ] Phone: the category chip shown is whole and near the middle of the row, when the list opens
      and when you tap another one.
- [ ] TV: rest on a channel whose name is too long for its row: after a second it slides to its end,
      with soft edges and no letter cut in half, three times, then stops at its beginning.
- [ ] A channel with an Arabic name: its number stays at its place before the name.

**Movies** (phone: the **Movies** chip at the start of the categories; TV: in the channel list,
press ◀ until the left edge, then ▼ to **Movies**)

- [ ] Browse the categories and posters; search for a film by name.
- [ ] TV: two rows of posters; ▼ moves a row, **CH+ CH−** two rows. **Order** above the posters
      (▲ from the first row) sorts them: newest first, A–Z, by year, top rated.
- [ ] **Languages** at the top: turn one off; its categories and films leave the lists and search.
      Turn it back on.
- [ ] TV: type a name, then the keyboard's Search key: the first poster found gets the focus.
      **Back**: you are back where you started the search.
- [ ] Open a film: its page, then **Play**.
- [ ] While it plays: any arrow or OK shows the controls; pause, the time bar (◀ ▶ on it), 10 s
      back and 30 s forward, sound and subtitles. They hide by themselves after 5 s.
- [ ] Watch a minute, press **Back**: the film's page now offers **Resume from …**, and the film is
      under **Continue watching**, where OK plays it on and holding OK (a long press on a phone)
      opens its page.
- [ ] The film under **Test cases** (*… HLS behind .mp4*) should play too.

**Series** (the **Series** chip, or **Series** under Movies on the TV)

- [ ] Open a series: its seasons and episodes.
- [ ] Play an episode; let it end (or skip to near its end): in the last 15 s a card says which
      episode is next and counts down, then the next one starts by itself.
- [ ] Back to the series: it shows how far each episode was watched, and offers the next one.
- [ ] Episodes are named without the series' name or S01E02 repeated (*Episode 2* when the provider
      gives no other name).
- [ ] Under **Continue watching**, OK plays the next episode at once; holding OK opens the series.

**Back to live TV**

- [ ] Press **Back** from Movies or Series: the channel you were watching comes back.

## 5. Report what you find

Use the **feedback address shown on the test invitation page**. Please include:

- your phone or TV model and its Android version (Settings → About);
- what you did, what you expected, and what happened, with the time it happened;
- a screenshot or a short screen recording if you can;
- for a channel or film that would not play: a photo or screenshot of MotionTV's
  **Settings → Diagnostics → History**, which says what the server answered;
- if channels seem slow to change: the **Time to picture** line in **Settings → Diagnostics**,
  which says how long the last one took and what is typical.

Reviews on the Play Store page are public: please send problems through the feedback address
instead.
