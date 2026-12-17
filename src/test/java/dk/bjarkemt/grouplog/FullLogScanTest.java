package dk.bjarkemt.grouplog;

import static org.junit.Assert.*;

import com.google.gson.*;
import java.util.*;
import org.junit.Test;

public class FullLogScanTest {
  static class Source implements FullLogScan.Source {
    long player = 2468;
    boolean visible = true, searching;
    int total = 1, searches;
    Runnable onSearch = () -> {};
    Map<Integer, Integer> index = new HashMap<>();

    public Map<Integer, Integer> slotIds() {
      if (index == null) throw new IllegalStateException();
      return index;
    }

    public long account() {
      return player;
    }

    public String character() {
      return "Test";
    }

    public boolean open() {
      return visible;
    }

    public boolean searching() {
      return searching;
    }

    public int obtained() {
      return total;
    }

    public void search() {
      searches++;
      onSearch.run();
    }
  }

  private final Source game = new Source();
  private final FullLogScan scan = new FullLogScan(game);
  private final List<FullLog> results = new ArrayList<>();

  private Catalogue sample(int... ids) {
    JsonObject input =
        new Gson()
            .fromJson(
                "{version:1,announcement:'',bosses:[{id:'one',name:'Boss',aliases:'',category:'Bosses',iconId:null,drops:[]}]}",
                JsonObject.class);
    JsonArray list =
        input.getAsJsonArray("bosses").get(0).getAsJsonObject().getAsJsonArray("drops");
    for (int id : ids) {
      JsonObject d = new JsonObject();
      d.addProperty("name", "Drop " + list.size());
      d.addProperty("itemId", id);
      d.addProperty("rate", "");
      d.addProperty("aliases", "");
      d.addProperty("id", "drop" + list.size());
      list.add(d);
    }
    return new Catalogue(input);
  }

  private void begin(int total) {
    game.total = total;
    scan.start(sample(50, 51, 51, 52, 53, 13273), results::add);
  }

  private void send(int item, int qty) {
    scan.script(4100, new Object[] {4100, item, qty});
  }

  private void ticks(int n) {
    for (int i = 0; i < n; i++) scan.tick();
  }

  private FullLog last() {
    return results.get(results.size() - 1);
  }

  private void blocked() {
    assertFalse(scan.active());
    assertFalse(last().complete);
    assertTrue(last().items.isEmpty());
  }

  @Test
  public void capturesOnlyOneRequestedSearchAndSettlesAfterLastItem() {
    send(53, 3);
    game.onSearch = () -> send(50, 2);
    begin(4);
    scan.script(999, new Object[] {999, 53, 5});
    send(50, 2);
    send(53, 0);
    ticks(4);
    assertTrue(results.isEmpty());
    send(51, 1); // shared
    send(20000, 45); // outside the catalogue
    send(25624, 3); // collection interface ID
    ticks(2);
    assertTrue(results.isEmpty());
    ticks(1);
    assertEquals(1, game.searches);
    assertTrue(last().complete);
    assertEquals(Map.of(50, 2, 13273, 3), last().items);
    assertTrue(last().heading.startsWith("4 obtained · 2 matched"));
    assertTrue(last().details.contains("Shared drops"));
    send(52, 1);
    ticks(30);
    assertEquals(1, results.size());
    assertFalse(scan.active());
    assertEquals(2, last().items.size());
  }

  @Test
  public void preservesAliasDedupAndManualAmbiguity() {
    assertEquals(
        Map.of(13273, 4),
        FullLog.match(sample(13273), 1, "Test", Map.of(13273, 4, 25624, 4)).items);
    assertEquals(Map.of(25624, 3), FullLog.match(sample(25624), 1, "Test", Map.of(25624, 3)).items);
    assertTrue(FullLog.match(sample(13273, 13273), 1, "Test", Map.of(25624, 3)).items.isEmpty());
  }

  @Test
  public void refusesClosedSearchAlreadyOpenLoggedOutOrUnloaded() {
    game.visible = false;
    begin(1);
    blocked();
    game.visible = true;
    game.searching = true;
    begin(1);
    blocked();
    game.searching = false;
    begin(0);
    blocked();
    game.player = -1;
    begin(1);
    blocked();
    assertEquals(0, game.searches);
  }

  @Test
  public void noPartialDataAfterTimeoutOrUnexpectedCounts() {
    begin(2);
    send(50, 3);
    ticks(26);
    blocked();
    assertTrue(last().details.contains("1 of 2"));
    begin(1);
    ticks(26);
    blocked();
    begin(1);
    send(50, 3);
    send(52, 2);
    ticks(26);
    blocked();
    begin(1);
    send(52, 1);
    ticks(3);
    assertEquals(Map.of(52, 1), last().items);
  }

  @Test
  public void detectsInterruptedAndChangingSessions() {
    begin(1);
    send(50, 1);
    game.player++;
    ticks(1);
    blocked();
    begin(1);
    send(52, 1);
    game.visible = false;
    ticks(1);
    blocked();
    game.visible = true;
    begin(1);
    send(52, 1);
    game.total++;
    ticks(1);
    blocked();
    begin(1);
    send(52, 1);
    scan.interrupt();
    blocked();
    begin(1);
    send(52, 1);
    scan.clear();
    ticks(30);
    assertEquals(4, results.size());
  }

  @Test
  public void invalidEventOrContradictoryQuantitiesCannotBeSubmitted() {
    begin(1);
    scan.script(4100, null);
    ticks(1);
    blocked();
    begin(1);
    scan.script(4100, new Object[] {4100, "x", 3});
    ticks(1);
    blocked();
    begin(1);
    send(50, 1);
    send(50, 2);
    ticks(1);
    blocked();
    begin(1);
    send(50, -1);
    ticks(1);
    blocked();
    game.onSearch =
        () -> {
          throw new IllegalStateException();
        };
    begin(1);
    blocked();
  }

  @Test
  public void handlesLargeLogInBatches() {
    begin(1738);
    for (int j = 0; j < 1738; j++) {
      send(j == 0 ? 50 : 50000 + j, j + 1);
      if (j % 180 == 0) ticks(1);
    }
    ticks(3);
    assertTrue(last().complete);
    assertEquals(Map.of(50, 1), last().items);
    assertEquals(1, game.searches);
  }

  @Test
  public void surplusUsesGameListAndKeepsLateMatches() {
    begin(211);
    for (int i = 0; i < 214; i++) {
      int id = 40000 + i;
      game.index.put(id, id);
      send(id, 1);
    }
    ticks(4);
    assertTrue(results.isEmpty());
    game.index.put(25624, 13273);
    send(25624, 3);
    ticks(4);
    assertTrue(results.isEmpty());
    ticks(1);
    assertTrue(last().complete);
    assertEquals(Map.of(13273, 3), last().items);
    assertTrue(last().heading.startsWith("211 obtained"));
    assertTrue(last().details.contains("Search: 215 item IDs"));
    assertTrue(last().details.contains("Verified 215"));
    assertEquals(1, game.searches);
  }

  @Test
  public void surplusRejectsUnknownIdsEvenWhenInGroupCatalogue() {
    begin(211);
    for (int i = 0; i < 210; i++) {
      int id = 41000 + i;
      game.index.put(id, id);
      send(id, 1);
    }
    game.index.put(50, 50);
    send(50, 2);
    for (int id : new int[] {52, 53, 54, 55}) send(id, 9);
    ticks(5);
    assertEquals(Map.of(50, 2), last().items);
    assertTrue(last().details.contains("Verified 211"));
  }

  @Test
  public void duplicateDisplayIdsCannotInflateCoverageOrDisagree() {
    game.index.put(25624, 13273);
    game.index.put(13273, 13273);
    begin(2);
    send(25624, 3);
    send(13273, 3);
    send(99999, 2);
    ticks(5);
    blocked();
    assertTrue(last().details.contains("Only 1 distinct"));
    begin(1);
    send(25624, 3);
    send(13273, 4);
    ticks(5);
    blocked();
    begin(1);
    send(13273, 3);
    send(25624, 3);
    ticks(5);
    assertEquals(Map.of(13273, 3), last().items);
  }

  @Test
  public void noUploadOnCacheFailureOrUnsettledSurplus() {
    game.index = null;
    begin(1);
    send(50, 1);
    send(52, 1);
    ticks(5);
    blocked();
    assertTrue(last().details.contains("Could not load"));
    begin(1);
    for (int i = 0; i < 25; i++) {
      send(50, 1);
      send(52, 1);
      ticks(1);
    }
    blocked();
    assertTrue(last().details.contains("still arriving"));
  }

  @Test
  public void readsTabsSharedPagesAndReplacementIds() {
    Map<Integer, int[]> enums =
        Map.of(
            2102,
            new int[] {20, 30},
            21,
            new int[] {40, 50},
            31,
            new int[] {60},
            41,
            new int[] {50, 51},
            51,
            new int[] {51, 25624},
            61,
            new int[] {52, 0, -1});
    Map<Integer, Integer> slots =
        FullLogScan.indexSlots(
            enums::get,
            (id, param) -> {
              assertEquals(id < 40 ? 683 : 690, param);
              return id + 1;
            },
            new int[] {51, 999},
            new int[] {91, 1000});
    assertEquals(Map.of(50, 50, 51, 51, 91, 51, 52, 52, 13273, 13273, 25624, 13273), slots);
  }
}
