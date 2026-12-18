package dk.bjarkemt.grouplog;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

final class Website {
  static final String ORIGIN = "https://gim-log.dev";
  static final String MEMBER = "gim_m_[a-f0-9]{32}\\.[A-Za-z0-9_-]{43}";

  static final class Revoked extends IOException {}

  static final class ProfileLimit extends IOException {}

  static final class Conflict extends IOException {}

  private final String member;
  private final Gson gson;
  private final OkHttpClient client;
  private Catalogue cached;

  Website(OkHttpClient http, Gson gson, String member) {
    if (!member.matches(MEMBER)) throw new IllegalArgumentException();
    this.member = member;
    this.gson = gson;
    this.client =
        http.newBuilder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(15, TimeUnit.SECONDS)
            .build();
  }

  String memberToken() {
    return member;
  }

  private JsonObject post(String action, JsonObject payload) throws IOException {
    Request req =
        new Request.Builder()
            .url(ORIGIN + "/v1/" + action)
            .header("Authorization", "Bearer " + member)
            .header("Cache-Control", "no-store")
            .header("User-Agent", "GIM-Collection-Log/1.0.0 (RuneLite)")
            .post(RequestBody.create(MediaType.get("application/json"), gson.toJson(payload)))
            .build();
    try (Response r = client.newCall(req).execute()) {
      if (r.code() == 401) throw new Revoked();
      if (r.code() == 422 && action.equals("collection")) throw new ProfileLimit();
      if (r.code() == 409) throw new Conflict();
      if (r.code() != 200 || r.body() == null || r.body().source().request(1048577))
        throw new IOException("Bad response");
      return gson.fromJson(r.body().source().readUtf8(), JsonObject.class);
    }
  }

  String link() throws IOException {
    String code = post("handoff", new JsonObject()).get("code").getAsString();
    if (!code.matches(MEMBER.replace("gim_m_", "gim_c_")) || !code.regionMatches(6, member, 6, 32))
      throw new IOException();
    return ORIGIN + "/#login=" + code;
  }

  static final class Edit {
    final String key, undo, id = UUID.randomUUID().toString();

    final Integer removalRevision;

    Edit(String key, String undo) {
      this(key, undo, null);
    }

    private Edit(String key, String undo, Integer removalRevision) {
      this.key = key;
      this.undo = undo;
      this.removalRevision = removalRevision;
    }

    static Edit remove(String key, int revision) {
      return new Edit(key, null, revision);
    }

    boolean isAddition() {
      return undo == null && removalRevision == null;
    }
  }

  Catalogue.Snapshot sync(Edit edit) throws IOException {
    JsonObject p = new JsonObject();
    String action = "state";
    if (edit != null) {
      p.addProperty("key", edit.key);
      p.addProperty("requestId", edit.id);
      if (edit.removalRevision != null) {
        action = "remove";
        p.addProperty("revision", edit.removalRevision);
      } else {
        action = edit.undo == null ? "add" : "undo";
        if (edit.undo != null) p.addProperty("additionId", edit.undo);
      }
    }
    return snapshot(action, p);
  }

  Catalogue.Snapshot changeTarget(String previous, String target) throws IOException {
    JsonObject p = new JsonObject();
    p.addProperty("previous", previous);
    p.addProperty("target", target);
    return snapshot("target", p);
  }

  // Session only. The server merges positive quantities and retains omitted entries.
  private final SyncChanges changes = new SyncChanges();

  Catalogue.Snapshot automaticCollection(
      String secret, Catalogue.Snapshot previous, Map<Integer, Integer> items)
      throws IOException {
    Map<Integer, Integer> send = changes.select(secret, previous, items);
    if (send.isEmpty()) return previous;
    Catalogue.Snapshot next = collection(secret, previous, send, false);
    if (next.catalog.version == previous.catalog.version) changes.confirm(secret, next, items);
    return next;
  }

  Catalogue.Snapshot collection(
      String secret,
      Catalogue.Snapshot previous,
      Map<Integer, Integer> items,
      boolean forget)
      throws IOException {
    JsonObject p = new JsonObject();
    changes.clear();
    p.addProperty("secret", secret);
    if (!forget) {
      p.addProperty("revision", previous.version);
      JsonObject entries = new JsonObject();
      items.forEach((id, n) -> entries.addProperty(Integer.toString(id), n));
      p.add("items", entries);
    }
    return snapshot(forget ? "forgetcollection" : "collection", p);
  }

  private Catalogue.Snapshot snapshot(String action, JsonObject p) throws IOException {
    if (cached != null) p.addProperty("catalogVersion", cached.version);
    JsonObject data = post(action, p);
    Catalogue next = data.has("catalog") ? new Catalogue(data.getAsJsonObject("catalog")) : cached;
    if (next == null
        || next.version != data.get("catalogVersion").getAsInt()
        || (cached != null && next.version < cached.version))
      throw new IOException("Unexpected catalogue version");
    Catalogue.Snapshot snapshot = new Catalogue.Snapshot(next, data);
    cached = next;
    return snapshot;
  }
}
