package dk.bjarkemt.grouplog;

import static org.junit.Assert.*;

import com.google.gson.*;
import org.junit.Test;

public class CatalogueTest {
  private JsonObject sample() {
    return new Gson()
        .fromJson(
            "{version:1,announcement:'News',bosses:[{id:'one',name:'Zulrah',aliases:'snake',category:'Bosses',iconId:null,drops:[{id:'two',name:'Fang',rate:'1/512',aliases:'',itemId:null}]}]}",
            JsonObject.class);
  }

  @Test
  public void searchAndAlias() {
    Catalogue c = new Catalogue(sample());
    assertTrue(c.drops.get("two").matches("snake fang"));
    assertTrue(c.bosses.get(0).source("Zulrah"));
  }

  @Test
  public void rejectHtml() {
    JsonObject input = sample();
    input.addProperty("announcement", "<html>invalid");
    assertThrows(IllegalArgumentException.class, () -> new Catalogue(input));
  }

  @Test
  public void rejectDuplicate() {
    JsonObject input = sample();
    JsonArray list = input.getAsJsonArray("bosses");
    list.add(list.get(0).deepCopy());
    assertThrows(IllegalArgumentException.class, () -> new Catalogue(input));
  }
}
