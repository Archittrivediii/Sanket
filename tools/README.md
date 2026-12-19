# Root key tool

Runs on the organisation's computer only. It never goes into the app.

## Once: make the root key

```
./gradlew -q :tools:run --args="new-root"
```

This saves the root private key to `~/.sanket/root.key`, readable only by you, and prints the public key. Put the public key in `core/src/main/kotlin/org/sanket/core/trust/TrustRoot.kt` and rebuild the app.

- Keep a backup of `root.key` somewhere safe, such as an encrypted USB stick.
- Never put it in Git, chat, email or cloud storage.
- If it is lost, run `new-root` again, update `TrustRoot.kt`, rebuild the app and set everything up again.

## For each coordinator

```
./gradlew -q :tools:run --args="coordinator"
```

This makes a new coordinator key and pass, valid for 30 days (change it with `--days 7`), and shows them as a QR code in the terminal. Make the Terminal window full screen first: the code is about 115 columns wide. On the coordinator's phone, open Sanket, then **Setup**, then **Set up as coordinator**, and scan the code.

The code holds the coordinator's private key. Scan it in private, then clear the terminal (`clear`, or Cmd+K). Do not photograph or screenshot it.

Use `--root <file>` to read the root key from another place.
