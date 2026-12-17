package dk.bjarkemt.grouplog;

import java.util.*;
import java.util.function.Consumer;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.GameState;
import net.runelite.api.MenuAction;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.widgets.Widget;

// Client thread only. No listener retains collection data outside a user-requested scan.
final class FullLogScan {
  static final int ITEM_SCRIPT = 4100;
  static final int SEARCH_SCRIPT = 2240;
  private static final int QUIET_TICKS = 3, EXTRA_QUIET_TICKS = 5, TIMEOUT_TICKS = 25;

  interface Source {
    long account();

    String character();

    boolean open();

    boolean searching();

    int obtained();

    // Only needed if Search reports more item IDs than the obtained counter.
    Map<Integer, Integer> slotIds();

    void search();
  }

  static Source runeLite(Client client) {
    return new Source() {
      public long account() {
        return client.getGameState() == GameState.LOGGED_IN && client.getLocalPlayer() != null
            ? client.getAccountHash()
            : -1;
      }

      public String character() {
        return client.getLocalPlayer().getName();
      }

      public boolean open() {
        if (client.getVarbitValue(net.runelite.api.gameval.VarbitID.COLLECTION_POH_HOST_BOOK_OPEN)
            != 0) return false;
        Widget toggle = client.getWidget(InterfaceID.Collection.SEARCH_TOGGLE);
        return toggle != null && !toggle.isHidden();
      }

      public boolean searching() {
        Widget toggle = client.getWidget(InterfaceID.Collection.SEARCH_TOGGLE);
        String[] actions = toggle == null ? null : toggle.getActions();
        if (actions != null) for (String a : actions) if ("Back".equalsIgnoreCase(a)) return true;
        return false;
      }

      public int obtained() {
        return client.getVarpValue(VarPlayerID.COLLECTION_COUNT);
      }

      public Map<Integer, Integer> slotIds() {
        // Read the client's collection definitions, independently of our smaller boss catalogue.
        EnumComposition variants = client.getEnum(3721);
        return indexSlots(
            id -> client.getEnum(id).getIntVals(),
            (id, param) -> client.getStructComposition(id).getIntValue(param),
            variants.getKeys(),
            variants.getIntVals());
      }

      public void search() {
        // RuneLite's specific exception for collection retrieval. No other menu actions.
        client.menuAction(
            -1, InterfaceID.Collection.SEARCH_TOGGLE, MenuAction.CC_OP, 1, -1, "Search", null);
        client.runScript(SEARCH_SCRIPT);
      }
    };
  }

  // Enum 2102 lists tabs. Struct parameters 683 and 690 point to pages and their item lists.
  static Map<Integer, Integer> indexSlots(
      java.util.function.IntFunction<int[]> values,
      java.util.function.IntBinaryOperator param,
      int[] originals,
      int[] displays) {
    Map<Integer, Integer> index = new HashMap<>();
    for (int tab : values.apply(2102)) {
      if (tab <= 0) continue;
      for (int page : values.apply(param.applyAsInt(tab, 683))) {
        if (page <= 0) continue;
        for (int id : values.apply(param.applyAsInt(page, 690))) {
          if (id > 0) index.put(id, id);
        }
      }
    }
    if (originals.length != displays.length) throw new IllegalStateException("Item alias table");
    for (int i = 0; i < originals.length; i++) alias(index, originals[i], displays[i]);
    alias(index, ItemID.ABYSSALSIRE_UNSIRED, ItemID.ABYSSALSIRE_UNSIRED_DUMMY);
    return index;
  }

  private static void alias(Map<Integer, Integer> index, int original, int display) {
    if (original <= 0
        || display <= 0
        || (!index.containsKey(original) && !index.containsKey(display))) return;
    index.put(original, original);
    index.put(display, original);
  }

  private final Source source;
  private final Map<Integer, Integer> raw = new HashMap<>();
  private Consumer<FullLog> done;
  private long owner;
  private String name;
  private Catalogue catalog;
  private int expected, ticks, idle;
  private boolean invalid;

  FullLogScan(Source source) {
    this.source = source;
  }

  boolean active() {
    return done != null;
  }

  long current() {
    return source.account();
  }

  void start(Catalogue catalogue, Consumer<FullLog> callback) {
    if (active()) {
      callback.accept(FullLog.blocked(-1, "", "A scan is already running."));
      return;
    }
    done = callback;
    owner = -1;
    name = "";
    catalog = catalogue;
    ticks = idle = 0;
    invalid = false;
    try {
      owner = current();
      if (owner == 0 || owner == -1) {
        fail("Log in to OSRS first.");
        return;
      }
      name = source.character();
      if (!source.open()) {
        fail("Open the in-game Collection Log, leave it open and retry.");
        return;
      }
      if (source.searching()) {
        fail("Leave Collection Log search with Back, then retry.");
        return;
      }
      expected = source.obtained();
      if (expected <= 0 || expected > 10000) {
        fail("No obtained slots reported. Wait for the log to load, then retry.");
        return;
      }
      // Arm the listener before triggering search. Some clients deliver items immediately.
      source.search();
    } catch (RuntimeException ex) {
      fail("Could not start log search. Reopen the Collection Log and retry.");
    }
  }

  void script(int script, Object[] args) {
    if (!active() || script != ITEM_SCRIPT) return;
    idle = 0;
    if (args == null
        || args.length < 3
        || !(args[1] instanceof Integer)
        || !(args[2] instanceof Integer)) {
      invalid = true;
      return;
    }
    int id = (Integer) args[1], qty = (Integer) args[2];
    if (qty == 0) return;
    if (id <= 0 || qty < 0 || qty > 999999999) {
      invalid = true;
      return;
    }
    Integer earlier = raw.putIfAbsent(id, qty);
    if (raw.size() > 10000 || (earlier != null && earlier != qty)) invalid = true;
  }

  void tick() {
    if (!active()) return;
    try {
      if (current() != owner) {
        interrupt();
        return;
      }
      if (!source.open()) {
        fail("Log closed. Leave the Collection Log open until scanning finishes.");
        return;
      }
      if (source.obtained() != expected) {
        fail("The log total changed. Reopen it and try again.");
        return;
      }
      if (invalid) {
        fail("An item quantity was unreadable or changed. Reopen the log and retry.");
        return;
      }
      ticks++;
      idle++;
      if (raw.size() == expected && idle >= QUIET_TICKS) {
        finish(FullLog.match(catalog, owner, name, raw));
      } else if (raw.size() > expected && idle >= EXTRA_QUIET_TICKS) {
        reconcileExtraIds();
      } else if (ticks >= TIMEOUT_TICKS && raw.size() >= expected) {
        fail("Items were still arriving. Reopen your log and wait for Search to finish.");
      } else if (ticks >= TIMEOUT_TICKS || (idle >= 8 && !raw.isEmpty())) {
        fail(
            "Read "
                + raw.size()
                + " of "
                + expected
                + " obtained slots. A partial scan cannot be shared. Reopen the log and retry.");
      }
    } catch (RuntimeException e) {
      fail("The collection could not be read. Reopen it and retry.");
    }
  }

  private void reconcileExtraIds() {
    // The title counts slots, whereas Search reports IDs. Never trim by arrival order.
    String counts = "Game total: " + expected + " slots. Search: " + raw.size() + " item IDs. ";
    Map<Integer, Integer> index;
    try {
      index = source.slotIds();
    } catch (RuntimeException e) {
      fail(counts + "Could not load the game's collection list. Check the RuneLite version.");
      return;
    }
    Map<Integer, Integer> verified = new HashMap<>();
    for (Map.Entry<Integer, Integer> item : raw.entrySet()) {
      Integer slot = index.get(item.getKey());
      if (slot == null) continue;
      Integer previous = verified.putIfAbsent(slot, item.getValue());
      if (previous != null && !previous.equals(item.getValue())) {
        fail(counts + "Two variants of one item disagree on quantity. Nothing sent.");
        return;
      }
    }
    if (verified.size() < expected) {
      fail(
          counts
              + "Only "
              + verified.size()
              + " distinct entries verified against the game's collection list. Nothing sent.");
      return;
    }
    // Accept a settled surplus of known entries. The service only upserts explicit matches.
    String report =
        counts
            + "Verified "
            + verified.size()
            + " distinct entries against the game's collection list.";
    finish(FullLog.match(catalog, owner, name, verified, expected, report));
  }

  void interrupt() {
    if (!active()) return;
    owner = -1;
    fail("Login changed. Scan cancelled.");
  }

  void fail(String reason) {
    if (active()) finish(FullLog.blocked(owner, name, reason));
  }

  private void finish(FullLog result) {
    Consumer<FullLog> callback = done;
    clear();
    callback.accept(result);
  }

  void clear() {
    done = null;
    raw.clear();
    name = null;
    owner = -1;
    catalog = null;
  }
}
