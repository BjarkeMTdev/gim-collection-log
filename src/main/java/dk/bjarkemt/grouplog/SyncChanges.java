package dk.bjarkemt.grouplog;

import java.util.HashMap;
import java.util.Map;

/** Last confirmed scan for this connection. Never persist collection snapshots. */
final class SyncChanges {
  private String profile;
  private int catalogue;
  private Map<Integer, Integer> counts = Map.of();
  private Map<String, Integer> revisions = Map.of();

  void clear() {
    profile = null;
    counts = Map.of();
    revisions = Map.of();
  }

  void confirm(String key, Catalogue.Snapshot response, Map<Integer, Integer> matches) {
    profile = key;
    catalogue = response.catalog.version;
    counts = Map.copyOf(matches);
    revisions = Map.copyOf(response.revisions);
  }

  Map<Integer, Integer> select(
      String key, Catalogue.Snapshot current, Map<Integer, Integer> matches) {
    if (!key.equals(profile) || current.catalog.version != catalogue) return matches;

    // A changed item revision can mean the server lost or removed that contribution.
    // Unrelated changes (such as a target edit) do not require re-sending the log.
    Map<Integer, Integer> send = new HashMap<>(matches);
    for (Catalogue.Drop drop : current.catalog.drops.values()) {
      Integer quantity = matches.get(drop.itemId);
      Integer revision = revisions.get(drop.key);
      if (quantity != null && quantity.equals(counts.get(drop.itemId))
          && revision != null && revision.equals(current.revisions.get(drop.key))) {
        send.remove(drop.itemId);
      }
    }
    return send;
  }
}
