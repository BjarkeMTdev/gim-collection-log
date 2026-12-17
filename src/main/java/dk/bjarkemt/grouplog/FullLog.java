package dk.bjarkemt.grouplog;

import java.util.*;
import net.runelite.api.gameval.ItemID;

// Immutable review data. Only the matched item map can be sent to the service.
final class FullLog {
  final long account;
  final String character;
  final Map<Integer, Integer> items;
  final String heading, details;
  final int bosses;
  final boolean complete;

  private FullLog(
      long account,
      String character,
      Map<Integer, Integer> items,
      String heading,
      String details,
      int bosses,
      boolean complete) {
    this.account = account;
    this.character = character;
    this.items = Map.copyOf(items);
    this.heading = heading;
    this.details = details;
    this.bosses = bosses;
    this.complete = complete;
  }

  static FullLog blocked(long account, String name, String reason) {
    return new FullLog(account, name, Map.of(), "No changes made", reason, 0, false);
  }

  static FullLog match(Catalogue catalog, long account, String name, Map<Integer, Integer> raw) {
    return match(catalog, account, name, raw, raw.size(), "");
  }

  static FullLog match(
      Catalogue catalog,
      long account,
      String name,
      Map<Integer, Integer> raw,
      int obtained,
      String report) {
    Map<Integer, Catalogue.Drop> lookup = new HashMap<>();
    for (Catalogue.Drop drop : catalog.drops.values()) {
      if (drop.itemId > 0) lookup.put(drop.itemId, lookup.containsKey(drop.itemId) ? null : drop);
    }
    Map<Integer, Integer> matches = new TreeMap<>();
    Set<String> ambiguous = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    int unmatched = 0;
    for (Map.Entry<Integer, Integer> e : raw.entrySet()) {
      int id = e.getKey();
      // The collection interface can display a different ID for Unsired.
      if (id == ItemID.ABYSSALSIRE_UNSIRED_DUMMY
          && !lookup.containsKey(id)
          && lookup.containsKey(ItemID.ABYSSALSIRE_UNSIRED)) id = ItemID.ABYSSALSIRE_UNSIRED;
      if (!lookup.containsKey(id)) {
        unmatched++;
        continue;
      }
      if (lookup.get(id) == null) {
        for (Catalogue.Drop d : catalog.drops.values())
          if (d.itemId == id) {
            ambiguous.add(d.name);
            break;
          }
        continue;
      }
      matches.merge(id, e.getValue(), Math::max);
    }
    int sources = 0;
    StringBuilder body = new StringBuilder();
    if (!report.isEmpty()) body.append(report).append("\n\n");
    for (Catalogue.Boss boss : catalog.bosses) {
      boolean started = false;
      for (Catalogue.Drop d : boss.drops) {
        Integer n = matches.get(d.itemId);
        if (n == null) continue;
        if (!started) {
          if (sources++ > 0) body.append("\n");
          body.append(boss.name).append("\n");
          started = true;
        }
        body.append("    ").append(d.name).append("  ×").append(n).append("\n");
      }
    }
    if (matches.isEmpty()) body.append("No obtained items matched a single catalogue entry.\n");
    if (!ambiguous.isEmpty())
      body.append("\nShared drops to record manually\n")
          .append(String.join(", ", ambiguous))
          .append("\n");
    if (unmatched > 0) body.append("\nOutside this catalogue and skipped: ").append(unmatched);
    return new FullLog(
        account,
        name,
        matches,
        obtained
            + " obtained · "
            + matches.size()
            + " matched · "
            + sources
            + (sources == 1 ? " source" : " sources"),
        body.toString().trim(),
        sources,
        true);
  }
}
