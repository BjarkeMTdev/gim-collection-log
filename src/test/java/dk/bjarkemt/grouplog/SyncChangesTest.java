package dk.bjarkemt.grouplog;

import static org.junit.Assert.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Map;
import org.junit.Test;

public class SyncChangesTest {
  private final SyncChanges changes = new SyncChanges();
  private final Map<Integer, Integer> items = Map.of(42, 3, 43, 4);

  private Catalogue.Snapshot state(int version, int revision) {
    JsonObject catalog = new JsonParser().parse(
        "{announcement:'',bosses:[{id:'one',name:'Boss',category:'Bosses',aliases:'',"
            + "iconId:null,drops:[{id:'a',name:'A',itemId:42,rate:'',aliases:''},"
            + "{id:'b',name:'B',itemId:43,rate:'',aliases:''}]}]}").getAsJsonObject();
    catalog.addProperty("version", version);
    JsonObject group = new JsonParser().parse(
        "{name:'Group',target:'',counts:{a:3,b:4},kc:{},firstKC:{},lastKC:{},revisions:{b:1}}")
        .getAsJsonObject();
    group.getAsJsonObject("revisions").addProperty("a", revision);
    group.addProperty("version", revision + 10);
    return new Catalogue.Snapshot(new Catalogue(catalog), group);
  }

  @Test public void initialAndClearedScansSendAllMatches() {
    assertEquals(items, changes.select("one", state(1, 1), items));
    changes.confirm("one", state(1, 1), items);
    changes.clear();
    assertEquals(items, changes.select("one", state(1, 1), items));
  }

  @Test public void sendOnlyNewOrChangedAmounts() {
    changes.confirm("one", state(1, 1), Map.of(42, 3));
    assertEquals(Map.of(43, 4), changes.select("one", state(1, 1), items));
    changes.confirm("one", state(1, 1), items);
    assertTrue(changes.select("one", state(1, 1), items).isEmpty());
    assertEquals(Map.of(42, 4), changes.select("one", state(1, 1), Map.of(42, 4, 43, 4)));
  }

  @Test public void recheckOnlyRevisedEntries() {
    changes.confirm("one", state(1, 1), items);
    assertEquals(Map.of(42, 3), changes.select("one", state(1, 2), items));
    Catalogue.Snapshot next = state(1, 1);
    next.revisions.remove("b");
    assertEquals(Map.of(43, 4), changes.select("one", next, items));
  }

  @Test public void neverMixProfilesOrCatalogues() {
    changes.confirm("one", state(1, 1), items);
    assertEquals(items, changes.select("two", state(1, 1), items));
    assertEquals(items, changes.select("one", state(2, 1), items));
  }
}
