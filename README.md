# GIM Collection Log

Find the drops your team still needs, set a shared target and update quantities from the RuneLite sidebar. Group KC appears once per boss. Items show first and latest KC when available.

<img src="docs/signin.png" width="230" alt="Sign in with remembering disabled"> <img src="docs/bosses.png" width="230" alt="Boss list and filters"> <img src="docs/drops.png" width="230" alt="Zulrah drops and duplicate controls">

Sidebar rendered with synthetic test data and sample sprites. Colours, fonts and controls may vary in RuneLite.

> Created using intellectual property belonging to Jagex Limited under the terms of Jagex's Fan Content Policy. This content is not endorsed by or affiliated with Jagex.

[Jagex Fan Content Policy](https://legal.jagex.com/docs/policies/fan-content-policy)

## Credits and licensing

Choose **Credits & licences** in the sidebar to read the notices and image sources offline, even before signing in. The website has a matching [credits page](https://gim-log.dev/credits/).

[Third-party notices](THIRD-PARTY-NOTICES.md) · [Image sources](src/main/resources/ARTWORK.md)

For licensing questions, copyright enquiries or requests to correct a credit, email BjarkeMTdev at [dev@bjarkemt.dk](mailto:dev@bjarkemt.dk). Please identify the work and where it appears.

## Play as a group

[GIM Collection Log](https://gim-log.dev/) · [Setup](https://gim-log.dev/guide/) · [Privacy](https://gim-log.dev/privacy/)

Maintained by BjarkeMTdev. This is a third-party service. Use a disposable group for testing. See the [network and client API review](REVIEW.md).

One person [creates the log](https://gim-log.dev/#create) and keeps the private owner key. Teammates enter the shared member token in the RuneLite sidebar. Never enter your game password. Search by boss or drop and filter for missing items. The website and plugin share the same data.

## Collection sync

Start with automatic sharing off. Open your own in-game Collection Log.
Click Sync entire log, inspect the character, group and matched quantities,
then choose Share all matches or Cancel. Search may open in the game.
Keep the log open until the upload completes. Choose Open on web to check.


For automatic sharing, enable Auto-sync on open and confirm once. Close
and reopen your log. Wait for Log synced. Reopen it again. An unchanged
log must leave counts unchanged. Let a second tester sync a different
character from their own PC. Compare one common item on both clients and
the site after refresh. For example, 3 and 2 give 5 in a fresh group.
If both upload at once and one reports a conflict, refresh that sidebar
and reopen the log to retry. Check that First KC and Latest KC, if recorded,
remain on items and Group KC appears once on the boss.

## Privacy and removal
The plugin checks for changes every 90 seconds while the connected sidebar is active. Each automatic scan checks group state. The first automatic upload shares all positive matches. During the same connection, later scans skip unchanged matches with confirmed item revisions. A new connection, profile or catalogue can require a full upload again. Manual sharing always sends the reviewed items.

Connecting sends your IP, group token and edits to the hosted service.
**Remember on this device** starts unchecked for a new login. Checking it saves the member token as plain text. Sign out to clear a previously saved login. Leave it off on shared PCs. Saving a login alone does not enable collection sharing.
A sync sends matched item IDs, counts, revisions and a random profile key.
The sync payload excludes your character name and account ID. The optional
website KC roster is separate and sends saved names to Wise Old Man.
The server stores counts under the profile key digest. Group members see
totals and may infer individual changes. A manual count is a floor. A
manual 3 plus a synced 3 displays 3. Unmatched items remain unchanged.
One device per character, five profiles per group. Another device or losing
the local profile key may cause duplicate contributions. There is no cross-device profile recovery.

Uncheck Auto-sync on open to stop future automatic sends. In-flight requests
can finish. Sign-out preserves the profile and consent. To remove the
contribution before switching PCs, connect with the same character, group
and device. Choose Sync entire log, Remove my sync, then Remove all items.
Manual changes and exported files remain. The owner can delete a test
group. Hosting backups may outlast deletion.

## Shared target

Click the gold target to open its boss and see the full drop list. A gold line marks the target. Click × in the search bar to return to the catalogue.

Any member can hover over the target and click the pencil on the right, or use Tab to focus it. For a first target, click **Set group target**. Search or expand a boss and click **Set** beside a drop to save it for everyone. Use **Clear target** to remove it or **Cancel** to go back without saving. The picker leaves drop counts and KC untouched. If another member changes the target while you choose, the sidebar loads their choice and lets you decide again. Other members see changes on refresh or the next automatic update.

## Drops and counts

The sidebar includes boss images and shows inventory sprites from RuneLite next to the drop names. The two outfit entries use their tops. An entry without an item ID shows a question mark. Hover over the image to see the full name and ID.

Hover over an empty box to see a checkmark. Click it to record the first copy. The green number shows the shared total in the same column as the empty boxes. Hover over the number to reveal both buttons. Click **+** on the left to add one or **−** on the right to remove the newest copy. Removing the last copy clears that item’s first and latest KC. Removing a duplicate restores the previous recorded KC when available. Group boss KC stays unchanged. If a teammate changed the count, refresh before trying again. Undo reverses the last confirmed sidebar addition until refresh. Use Retry after an uncertain save to reuse the same request ID. Inspect the quantity before making another edit. Optional Loot Tracker suggestions require a manual click to record any change. Some variants will not match.

Group KC adds lifetime player kills, counting each credited participant. ≈ marks Wise Old Man snapshots and + marks partial coverage. A dash means unknown. First and latest KC use the available total when the item was recorded. Correct historical first KC on the website. Exact quantity changes reset duplicate history. Zero clears the first KC too.

## Maintainer build

Use JDK 21 and run `./gradlew clean test run` (Windows `gradlew.bat clean test run`) in the repository root. This launches RuneLite in developer mode after tests pass. Use `./gradlew clean test` for tests alone. The client connects to https://gim-log.dev and edits affect the connected group.

The [BSD licence](LICENSE) covers the plugin code. Artwork and bundled dependencies have separate terms listed above.
