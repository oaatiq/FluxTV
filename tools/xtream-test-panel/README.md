# MotionTV test panel

A pretend Xtream Codes account on the internet, for Google Play's reviewers and the closed test's
testers: a server address, a user name and a password that sign in like a real provider's, with
live channels and their guide, **Movies** and **Series**. It holds only public test signals and the
Blender Foundation's openly licensed films (CC BY), so Google can check the rights to all of it, and
everything in it suits all ages (the store rating is PEGI 7; keep it so).

| Section | What it holds |
|---|---|
| Live TV | 4 channels (public HLS test streams), with an hour-by-hour pretend guide |
| Movies | *Big Buck Bunny*, *Elephants Dream*, and *Big Buck Bunny* again as HLS |
| Series | *Caminandes*: *Llama Drama*, *Gran Dillama*, *Llamigos* |

Never give reviewers or testers a real provider's account, and never use the "free Xtream codes"
posted online: they are someone else's, mostly pirated, and would get the app removed.

It is a Cloudflare Worker (`worker.js`): free, always on, HTTPS, nothing to keep running. It sends
no video itself: the account allows HLS only, and every channel, film and episode answers with a
redirect to where it is published (the test streams' own servers and the Internet Archive). So the
free plan's 100,000 requests a day are far more than a review and a test use. The user name and
password are the Worker's secrets, never in the repository. `tools/mock_xtream_server.py` is the
same panel for the computer, with the tricks real panels play (screen limits, ended accounts…);
this one leaves them out, so reviewers see one that works.

## Try it on this computer

Node 18 or later, nothing to install:

```bash
node tools/xtream-test-panel/local.mjs 8080 tester tester
```

From the Android emulator, sign in with server `http://10.0.2.2:8080`, user name and password
`tester`. Its log never shows the password.

## Put it on the internet (once)

1. Make a free Cloudflare account at <https://dash.cloudflare.com/sign-up>, and verify its email.
2. In this folder, sign in to it (a browser page opens; allow Wrangler):

   ```bash
   cd tools/xtream-test-panel && npx wrangler login
   ```

3. Give it its account: a user name, then a long password of your own (the password is never shown
   again; keep it with the release key's other secrets):

   ```bash
   npx wrangler secret put XTREAM_USER
   ```

   ```bash
   npx wrangler secret put XTREAM_PASSWORD
   ```

4. Publish it:

   ```bash
   npx wrangler deploy
   ```

   It prints its address, `https://motiontv-test-panel.SUBDOMAIN.workers.dev` (SUBDOMAIN: the one
   Cloudflare chose for the account, which the first deploy may ask for). Open it in a browser: it
   answers *MotionTV test panel*.

5. Sign in from MotionTV on a phone on mobile data, as a reviewer would: **Settings → Playlists →
   Sign in with user name and password**, the address above as the server, the user name and
   password. Live TV plays; **Movies** and **Series** (the chips at the start of the categories)
   list and play the films.

After a change to `worker.js`, `npx wrangler deploy` again. To change the password,
`npx wrangler secret put XTREAM_PASSWORD` (it takes effect at once; send testers the new one).

## Give it to Google and the testers

- **Play Console → App content → App access**: see *App access* in `play/README.md`.
- **Testers**: send the server address, user name and password privately (never in the repository,
  the listing or the public group), with the testers' guide `play/TESTING.md`.

Keep the Worker up while a review or the closed test is under way. If it is ever removed, the
reviewers' sign-in fails and the review can be rejected for *App access*.
