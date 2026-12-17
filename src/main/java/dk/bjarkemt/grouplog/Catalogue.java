package dk.bjarkemt.grouplog;

import com.google.gson.*;
import java.util.*;

// All display text is plain. No links, scripts, classes, image URLs or expressions are accepted.
final class Catalogue {
  static String field(JsonObject o, String key, int max) {
    JsonElement element = o.get(key);
    if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString())
      throw new IllegalArgumentException();
    String s = element.getAsString();
    if (s.length() > max || s.matches("(?s).*[<>\\p{Cntrl}].*"))
      throw new IllegalArgumentException();
    return s;
  }

  static int number(JsonElement e) {
    if (!e.getAsString().matches("[0-9]{1,9}")) throw new IllegalArgumentException();
    return e.getAsInt();
  }

  static String norm(String text) {
    return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
  }

  static final class Drop {
    final Boss boss;
    final String key, name, rate, search;
    final int itemId;

    Drop(Boss boss, JsonObject d) {
      this.boss = boss;
      key = field(d, "id", 200);
      name = field(d, "name", 80);
      rate = field(d, "rate", 20);
      itemId = d.get("itemId").isJsonNull() ? 0 : number(d.get("itemId"));
      if (itemId > 100000 || key.isBlank() || name.isBlank()) throw new IllegalArgumentException();
      search =
          norm(boss.name)
              + " "
              + norm(boss.aliases)
              + " "
              + norm(name)
              + " "
              + norm(field(d, "aliases", 120))
              + " "
              + itemId;
    }

    boolean matches(String query) {
      for (String part : query.split("\\s+")) if (!search.contains(norm(part))) return false;
      return true;
    }
  }

  static final class Boss {
    final String id, name, aliases;
    final int iconId;
    final List<Drop> drops = new ArrayList<>();

    Boss(JsonObject b) {
      id = field(b, "id", 100);
      name = field(b, "name", 80);
      aliases = field(b, "aliases", 120) + " " + field(b, "category", 32);
      iconId = b.get("iconId").isJsonNull() ? 0 : number(b.get("iconId"));
      if (iconId > 100000 || id.isBlank() || name.isBlank()) throw new IllegalArgumentException();
      for (JsonElement d : b.getAsJsonArray("drops"))
        drops.add(new Drop(this, d.getAsJsonObject()));
      if (drops.isEmpty()) throw new IllegalArgumentException();
    }

    boolean source(String s) {
      String q =
          norm(s).replaceFirst("^the", "").replaceFirst("(challengemode|expertmode|hardmode)$", "");
      if (q.isEmpty()) return false;
      for (String part : (name + " & " + aliases.split(" ")[0]).split(" & "))
        if (norm(part).replaceFirst("^the", "").equals(q)) return true;
      return false;
    }
  }

  final int version;
  final String announcement;
  final List<Boss> bosses = new ArrayList<>();
  final Map<String, Drop> drops = new HashMap<>();

  Catalogue(JsonObject data) {
    version = number(data.get("version"));
    announcement = field(data, "announcement", 200);
    Set<String> ids = new HashSet<>();
    for (JsonElement el : data.getAsJsonArray("bosses")) {
      Boss boss = new Boss(el.getAsJsonObject());
      if (!ids.add(boss.id)) throw new IllegalArgumentException();
      bosses.add(boss);
      for (Drop d : boss.drops) {
        if (!ids.add(d.key)) throw new IllegalArgumentException();
        drops.put(d.key, d);
      }
    }
    if (bosses.isEmpty() || bosses.size() > 250 || ids.size() > 1600)
      throw new IllegalArgumentException();
    bosses.sort(Comparator.comparing(b -> b.name, String.CASE_INSENSITIVE_ORDER));
  }

  static final class Snapshot {
    final Catalogue catalog;
    final String group, target;
    final int version;
    final boolean collectionPreview;
    final Set<String> atSyncMinimum = new HashSet<>();
    final Map<String, Integer> counts = new HashMap<>(), revisions = new HashMap<>();
    final Map<String, String> total = new HashMap<>(),
        first = new HashMap<>(),
        latest = new HashMap<>();

    Snapshot(Catalogue catalog, JsonObject data) {
      this.catalog = catalog;
      version = data.has("version") ? number(data.get("version")) : 0;
      collectionPreview =
          data.has("collectionPreview") && data.get("collectionPreview").getAsBoolean();
      group = field(data, "name", 24);
      target = field(data, "target", 200);
      JsonObject c = data.getAsJsonObject("counts");
      JsonObject versions = data.getAsJsonObject("revisions");
      if (data.has("atSyncMinimum")) {
        for (JsonElement item : data.getAsJsonArray("atSyncMinimum")) {
          String key = item.getAsString();
          if (catalog.drops.containsKey(key)) atSyncMinimum.add(key);
        }
      }
      for (Boss b : catalog.bosses) {
        total.put(b.id, kc(data, "kc", b.id));
        for (Drop d : b.drops) {
          if (c.has(d.key)) counts.put(d.key, number(c.get(d.key)));
          if (versions != null && versions.has(d.key))
            revisions.put(d.key, number(versions.get(d.key)));
          first.put(d.key, kc(data, "firstKC", d.key));
          latest.put(d.key, kc(data, "lastKC", d.key));
        }
      }
    }

    private String kc(JsonObject data, String field, String key) {
      JsonElement entry = data.getAsJsonObject(field).get(key);
      if (entry == null || entry.isJsonNull()) return "—";
      JsonObject obj = entry.getAsJsonObject();
      String n = String.format(Locale.US, "%,d", number(obj.get("n")));
      switch (obj.get("source").getAsString()) {
        case "manual":
          return n;
        case "partial":
          return n + "+";
        case "wom":
          return "≈" + n;
        default:
          throw new IllegalArgumentException();
      }
    }

    int count(Drop d) {
      return counts.getOrDefault(d.key, 0);
    }
  }
}
