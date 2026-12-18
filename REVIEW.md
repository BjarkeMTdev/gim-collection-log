# GIM Collection Log 1.0.0 review guide

BjarkeMTdev operates [gim-log.dev](https://gim-log.dev/) on Cloudflare. [Privacy and deletion](https://gim-log.dev/privacy/) · [Support](mailto:dev@bjarkemt.dk) · [RuneLite Plugin Hub](https://github.com/runelite/plugin-hub)

## What leaves the client

[Website.java](src/main/java/dk/bjarkemt/grouplog/Website.java) uses RuneLite's injected OkHttp client and Gson. It restricts plugin API calls to HTTPS POSTs under `https://gim-log.dev/v1/`, with redirects and automatic connection retries disabled. The service receives the network IP, a plugin user agent and the member token as a bearer credential. Snapshot requests include catalogue version information. Server responses supply data for the UI. No executable code is downloaded.

| Route | Trigger and additional data |
| --- | --- |
| state | Connect, active sidebar refresh (90 seconds), explicit refresh, recovery and automatic sync checks. This request can occur even if a collection upload is skipped. |
| add, remove, undo | Explicit item edits send the item key and request ID. Removal includes a revision. Undo includes the original addition ID. |
| target | A member selects or clears a target. Sends previous and chosen item keys. |
| collection | Confirmed manual share or consented automatic scan sends a random profile secret, group revision and matched item IDs with positive quantities. |
| forgetcollection | Confirmed removal identifies the profile by its secret. |
| handoff | Open on web requests a one-use code. The browser receives it in the URL fragment. Treat this URL as a credential. |

[LogPanel.java](src/main/java/dk/bjarkemt/grouplog/LogPanel.java) uses LinkBrowser for the fixed creation page and login handoff. The handoff code expires after 60 seconds. A browser session can last eight hours. Copy token writes to the system clipboard only on request. Clipboard managers can retain it. The optional website roster sends separately entered names to Wise Old Man. The plugin does not call Wise Old Man directly.

## Client events and collection search

See [GroupLogPlugin.java](src/main/java/dk/bjarkemt/grouplog/GroupLogPlugin.java), [AutoSyncGate.java](src/main/java/dk/bjarkemt/grouplog/AutoSyncGate.java) and [FullLogScan.java](src/main/java/dk/bjarkemt/grouplog/FullLogScan.java).

| API or event | Purpose and limits |
| --- | --- |
| ClientToolbar, ItemManager, resource streams | Add and remove the sidebar, load RuneLite item sprites and read packaged icons and credits. |
| LootReceived | Local suggestions only. Recording a suggestion requires a click. |
| getAccountHash, getLocalPlayer().getName() | Scope the local profile and consent, detect account changes and identify the character locally. Neither value is included in the collection payload. |
| WidgetLoaded, WidgetClosed, GameTick, VarbitChanged, GameStateChanged | Track opening and closing, account changes and scan progress. Automatic scans require consent and wait two ticks, with one attempt per opening. |
| getWidget, getVarbitValue, getVarpValue | Inspect the collection search toggle, exclude POH host books and check COLLECTION_COUNT. The player opens their own log. |
| menuAction, runScript | The only menu action selects Collection Search. Script 2240 requests the search listing. This can visibly switch the log to Search. |
| ScriptPreFired | During an active scan only, read item ID and quantity arguments from script 4100. |
| getEnum, getStructComposition | Map extra item IDs and variants to collection slots using client definitions when Search reports more IDs than the obtained count. Unresolved or incomplete scans stop without upload. |

The sensitive search calls for review are

```java
client.menuAction(-1, InterfaceID.Collection.SEARCH_TOGGLE, MenuAction.CC_OP, 1, -1, "Search", null);
client.runScript(SEARCH_SCRIPT); // 2240
```

## Minimising uploads and removing data

Manual sharing previews matches before sending. Automatic sharing starts off and requires confirmation for a character, token and origin. [FullLog.java](src/main/java/dk/bjarkemt/grouplog/FullLog.java) filters matches locally. Unmatched and ambiguous entries are excluded. [SyncChanges.java](src/main/java/dk/bjarkemt/grouplog/SyncChanges.java) keeps the last confirmed automatic quantities and revisions in memory. An unchanged quantity with the same known item revision can be skipped. New or uncertain revisions are resent. Empty changes skip the collection POST. Manual sharing, removal and a new connection invalidate the automatic baseline. Omitted entries remain on the server.

[LoginStore.java](src/main/java/dk/bjarkemt/grouplog/LoginStore.java) uses the RuneLite plugin directory. Remembering the token is optional and saves plain text. Existing saved logins are retained on upgrade. A random profile secret persists separately to identify repeat contributions. A legacy host string is used solely to reproduce a hashed local filename. Changing it would risk duplicate profiles. Automatic consent uses a separate hashed filename. Protect these files and exclude them from bug reports.

The service associates counts with a digest of the profile key. Members see aggregate counts but may infer changes. Turning off automatic sharing stops future attempts. In-flight requests can finish. Signing out clears the login while preserving profile and consent. Use **Remove my sync** on the original device and character to remove the profile and synced quantities. Manual counts, exports and retained backups can survive removal. See [third-party notices](THIRD-PARTY-NOTICES.md) and [artwork sources](src/main/resources/ARTWORK.md).
