package dk.bjarkemt.grouplog;

import com.google.gson.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.*;
import javax.swing.*;
import net.runelite.client.util.AsyncBufferedImage;
import net.runelite.client.util.Filepath;
import okhttp3.*;

public class LocalSmoke {
  static final java.util.concurrent.atomic.AtomicInteger uploads =
      new java.util.concurrent.atomic.AtomicInteger();
  static final OkHttpClient HTTP = new OkHttpClient.Builder()
      .followRedirects(false)
      .addInterceptor(chain -> {
        // Test-only transport. Never send simulated profiles or admin requests to the Worker.
        Request req = chain.request();
        if (!req.url().toString().startsWith(Website.ORIGIN + "/"))
          throw new java.io.IOException("Unexpected test destination");
        if (req.url().encodedPath().equals("/v1/collection")) uploads.incrementAndGet();
        HttpUrl loopback = req.url().newBuilder().scheme("http").host("127.0.0.1").port(8790).build();
        return chain.proceed(req.newBuilder().url(loopback).build());
      }).build();
  static final Gson JSON = new GsonBuilder().serializeNulls().create();

  static JsonObject call(String path, JsonObject data) throws Exception {
    Request r =
        new Request.Builder()
            .url(Website.ORIGIN + path)
            .header("X-GIM-Admin", "1")
            .post(RequestBody.create(MediaType.get("application/json"), JSON.toJson(data)))
            .build();
    try (Response resp = HTTP.newCall(r).execute()) {
      if (!resp.isSuccessful())
        throw new AssertionError(path + " " + resp.code() + " " + resp.body().string());
      return JSON.fromJson(resp.body().string(), JsonObject.class);
    }
  }

  static <T> T edt(Callable<T> fn) throws Exception {
    FutureTask<T> t = new FutureTask<>(fn);
    SwingUtilities.invokeAndWait(t);
    return t.get();
  }

  static Component find(Container p, String key) {
    for (Component c : p.getComponents()) {
      if (!c.isVisible()) continue;
      if (c instanceof JCheckBox && key.equals(((JCheckBox) c).getText())) return c;
      if (c instanceof JButton
          && (key.equals(((JButton) c).getText())
              || key.equals(c.getAccessibleContext().getAccessibleName()))) return c;
      if (c instanceof JTextField && key.equals("search")) return c;
      if (c instanceof JTextArea && key.equals(((JTextArea) c).getText())) return c;
      if (c instanceof JLabel
          && ((JLabel) c).getText() != null
          && (((JLabel) c).getText().startsWith(key)
              || key.equals(c.getAccessibleContext().getAccessibleName()))) return c;
      if (c instanceof Container) {
        Component hit = find((Container) c, key);
        if (hit != null) return hit;
      }
    }
    return null;
  }

  static JLabel findImage(Container p, BufferedImage image) {
    for (Component c : p.getComponents()) {
      if (c instanceof JLabel) {
        Icon icon = ((JLabel) c).getIcon();
        if (icon instanceof ImageIcon && ((ImageIcon) icon).getImage() == image) return (JLabel) c;
      } else if (c instanceof Container) {
        JLabel match = findImage((Container) c, image);
        if (match != null) return match;
      }
    }
    return null;
  }

  static void waitFor(LogPanel p, String name) throws Exception {
    for (int i = 0; i < 200; i++) {
      if (edt(() -> find(p, name) != null && find(p, name).isEnabled())) return;
      Thread.sleep(35);
    }
    throw new AssertionError("Missing " + name);
  }

  static void click(LogPanel p, String name) throws Exception {
    waitFor(p, name);
    edt(
        () -> {
          ((JButton) find(p, name)).doClick(0);
          return null;
        });
  }

  static void searchFor(LogPanel p, String query) throws Exception {
    edt(
        () -> {
          ((JTextField) find(p, "search")).setText(query);
          return null;
        });
  }

  static void layoutTree(Container parent) {
    parent.doLayout();
    for (Component c : parent.getComponents())
      if (c instanceof Container && c.isVisible()) layoutTree((Container) c);
  }

  static int centerX(LogPanel p, Component c) {
    if (c.getWidth() == 0) throw new AssertionError("Control has no width");
    return SwingUtilities.convertPoint(c, c.getWidth() / 2, 0, p).x;
  }

  static void mouse(Component c, int type, int x) {
    c.dispatchEvent(new MouseEvent(c, type, System.currentTimeMillis(), 0, x, 5, 0, false));
  }

  static void hoverCount(LogPanel p, int count, String item) throws Exception {
    String value = "Owned ×" + count + item;
    waitFor(p, value);
    edt(
        () -> {
          layoutTree(p);
          layoutTree(p);
          Component label = find(p, value);
          int x = centerX(p, label);
          if (find(p, "Add one" + item) != null || find(p, "Remove one" + item) != null)
            throw new AssertionError("Quantity buttons shown before hover");
          if (item.contains("Zulrah")) {
            for (String missing : new String[] {"Magma mutagen", "Jar of swamp", "Uncut onyx"}) {
              Component box = find(p, "Mark collected — Zulrah / " + missing);
              if (box == null || centerX(p, box) != x)
                throw new AssertionError("Misaligned " + missing);
            }
          }
          mouse(label, MouseEvent.MOUSE_ENTERED, 5);
          layoutTree(p);
          Component plus = find(p, "Add one" + item);
          Component minus = find(p, "Remove one" + item);
          if (plus == null
              || minus == null
              || centerX(p, label) != x
              || centerX(p, plus) >= x
              || centerX(p, minus) <= x)
            throw new AssertionError("Hover moved the count or failed to reveal its controls");
          mouse(label, MouseEvent.MOUSE_EXITED, label.getWidth() + 1);
          if (!minus.isVisible()) throw new AssertionError("Hover lost crossing to minus");
          mouse(minus, MouseEvent.MOUSE_ENTERED, 1);
          mouse(minus, MouseEvent.MOUSE_EXITED, minus.getWidth() + 1);
          layoutTree(p);
          if (plus.isVisible() || minus.isVisible() || centerX(p, label) != x)
            throw new AssertionError("Leaving the count failed to restore its layout");
          mouse(label, MouseEvent.MOUSE_ENTERED, 5);
          layoutTree(p);
          return null;
        });
  }

  static void exerciseTargets(LogPanel p, String member) throws Exception {
    String fang = "clog::{boss}::Zulrah::Magic fang";
    String onyx = "clog::{boss}::Zulrah::Uncut onyx";
    String otherOnyx = "clog::{boss}::Skotizo::Uncut onyx";
    Website teammate = new Website(HTTP, JSON, member);
    click(p, "Set group target");
    searchFor(p, "Uncut onyx");
    waitFor(p, "Set target — Skotizo / Uncut onyx");
    click(p, "Set target — Zulrah / Uncut onyx");
    waitFor(p, "Target saved");
    Catalogue.Snapshot state = teammate.sync(null);
    if (!onyx.equals(state.target) || !state.counts.isEmpty())
      throw new AssertionError("Target selection changed collection data");
    searchFor(p, "Skotizo");
    click(p, "Owned");
    edt(
        () -> {
          JButton bar = (JButton) find(p, "Target  ·  Uncut onyx");
          JButton edit = (JButton) find(p, "Edit group target");
          if (edit.getIcon() != null) throw new AssertionError("Pencil visible before hover");
          bar.getModel().setRollover(true);
          if (edit.getIcon() == null) throw new AssertionError("Hover did not reveal edit");
          bar.getModel().setRollover(false);
          edit.getModel().setRollover(true);
          if (edit.getIcon() == null) throw new AssertionError("Pencil disappeared over edit");
          edit.getModel().setRollover(false);
          if (edit.getIcon() != null) throw new AssertionError("Pencil visible after hover");
          return null;
        });
    click(p, "Target  ·  Uncut onyx");
    waitFor(p, "Mark collected — Zulrah / Magic fang");
    waitFor(p, "Mark collected — Zulrah / Uncut onyx");
    edt(
        () -> {
          if (find(p, "Skotizo") != null
              || find(p, "Zalcano") != null
              || !"Zulrah".equals(((JTextField) find(p, "search")).getText()))
            throw new AssertionError("Target must open only its own boss");
          return null;
        });
    click(p, "Edit group target");
    searchFor(p, "Magic fang");
    click(p, "Cancel");
    waitFor(p, "Mark collected — Zulrah / Magma mutagen");
    if (!onyx.equals(teammate.sync(null).target)) throw new AssertionError("Cancel saved a target");
    click(p, "Edit group target");
    searchFor(p, "Magic fang");
    teammate.changeTarget(onyx, otherOnyx);
    click(p, "Set target — Zulrah / Magic fang");
    waitFor(p, "Target changed elsewhere");
    click(p, "Target  ·  Uncut onyx");
    waitFor(p, "Mark collected — Skotizo / Dark claw");
    if (!otherOnyx.equals(teammate.sync(null).target))
      throw new AssertionError("Overwrote teammate");
    click(p, "Edit group target");
    searchFor(p, "Magic fang");
    click(p, "Set target — Zulrah / Magic fang");
    waitFor(p, "Target  ·  Magic fang");
    if (!fang.equals(teammate.sync(null).target)) throw new AssertionError("Target not shared");
    click(p, "Edit group target");
    click(p, "Clear target");
    waitFor(p, "Target cleared");
    waitFor(p, "Set group target");
    if (!teammate.sync(null).target.isEmpty()) throw new AssertionError("Target not cleared");
    System.out.println(
        "PASS: group targets, hover, exact boss, cancel, concurrent member and clear");
  }

  // One user request spanning multiple sources, including items outside our catalogue.
  static FullLog scan(Catalogue catalog, java.util.Map<Integer, Integer> items) {
    FullLogScanTest.Source game = new FullLogScanTest.Source();
    game.total = items.size();
    FullLogScan reader = new FullLogScan(game);
    java.util.List<FullLog> results = new java.util.ArrayList<>();
    reader.start(catalog, results::add);
    items.forEach((id, qty) -> reader.script(4100, new Object[] {4100, id, qty}));
    for (int i = 0; i < 4; i++) reader.tick();
    if (game.searches != 1 || results.size() != 1 || !results.get(0).complete)
      throw new AssertionError("Full scan failed");
    return results.get(0);
  }

  static Catalogue.Snapshot checkAll(Website site, Catalogue.Snapshot start, String secret)
      throws Exception {
    java.util.Map<Integer, Integer> obtained = new java.util.HashMap<>();
    for (int id : new int[] {4753, 4712, 4720, 4728, 4749, 4714, 4722, 4718, 4734})
      obtained.put(id, 1);
    obtained.put(4722, 2);
    obtained.put(4740, 2643);
    obtained.put(25624, 3);
    obtained.put(13275, 1);
    obtained.put(12932, 5);
    obtained.put(6571, 1); // Uncut onyx, multiple sources
    FullLog log = scan(start.catalog, obtained);
    if (log.items.size() != 12
        || log.items.get(4722) != 2
        || log.items.get(13273) != 3
        || log.items.get(12932) != 5
        || log.items.containsKey(4740)
        || log.items.containsKey(6571)
        || log.bosses < 3
        || !log.details.contains("Abyssal Sire")
        || !log.details.contains("Zulrah")
        || !log.details.contains("Dharok"))
      throw new AssertionError(log.heading + " " + log.details);
    Catalogue.Snapshot result = site.collection(secret, start, log.items, false);
    result = site.collection(secret, result, log.items, false);
    if (result.counts.size() != 12
        || result.counts.get("clog::{boss}::Abyssal Sire::Unsired") != 3
        || result.counts.get("clog::{boss}::Zulrah::Magic fang") != 5)
      throw new AssertionError("One upload across bosses or repeat sync failed");
    obtained.put(25624, 4);
    FullLog next = scan(start.catalog, obtained);
    site.collection(secret, result, next.items, false);
    result = site.sync(null);
    if (result.counts.get("clog::{boss}::Abyssal Sire::Unsired") != 4
        || result.counts.get("clog::{boss}::Abyssal Sire::Bludgeon claw") != 1)
      throw new AssertionError("Full sync update failed");
    System.out.println(
        "PASS: one search across Barrows, Sire and Zulrah, preserved quantities, Unsired alias,"
            + " ambiguous drops skipped and repeat sync");
    return site.collection(secret, result, java.util.Map.of(), true);
  }

  // Drive the real sidebar, credential store and loopback service without a game login.
  static void exerciseAuto(LoginStore store, String member, Website client) throws Exception {
    FullLogScanTest.Source game = new FullLogScanTest.Source();
    FullLogScan scan = new FullLogScan(game);
    ExecutorService worker = Executors.newSingleThreadExecutor();
    LogPanel panel =
        edt(
            () -> {
              LogPanel p =
                  new LogPanel(
                      HTTP,
                      JSON,
                      worker,
                      store,
                      id -> new AsyncBufferedImage(null, 36, 32, BufferedImage.TYPE_INT_ARGB));
              p.enableCollection(scan, Runnable::run);
              return p;
            });
    try {
      if (store.automatic(member, game.player)) throw new AssertionError("Opt-in must default off");
      store.automatic(member, game.player, true);
      if (store.automatic(member, game.player + 1))
        throw new AssertionError("Cross-account consent");
      edt(
          () -> {
            panel.observedAccount = game.player;
            panel.autoPlayer(game.player, "Fake Irons");
            return null;
          });
      // A saved login + consent should work before opening the sidebar.
      waitFor(panel, "Auto-sync on open");
      if (!edt(() -> ((JCheckBox) find(panel, "Auto-sync on open")).isSelected()))
        throw new AssertionError("Did not restore consent");
      game.total = 211;
      for (int id : new int[] {4722, 25624, 12932, 6571}) game.index.put(id, id);
      for (int i = 0; i < 211; i++) game.index.put(50000 + i, 50000 + i);
      int[] qty = {2};
      game.onSearch =
          () -> {
            for (int i = 0; i < 211; i++) scan.script(4100, new Object[] {4100, 50000 + i, 1});
            for (int id : new int[] {4722, 25624, 12932, 6571})
              scan.script(4100, new Object[] {4100, id, qty[0]});
          };
      int startUploads = uploads.get();
      for (int n = 1; n <= 3; n++) {
        if (n == 3) qty[0] = 3;
        panel.autoGate.opened(game.player, true);
        panel.autoGate.tick(game.player, true);
        AutoSyncGate.Opening opening = panel.autoGate.tick(game.player, true);
        edt(
            () -> {
              panel.autoStart(opening);
              for (int i = 0; i < 5; i++) scan.tick();
              return null;
            });
        waitFor(panel, "Log synced.");
        panel.autoGate.closed();
        Catalogue.Snapshot after = client.sync(null);
        if (uploads.get() != startUploads + (n == 3 ? 2 : 1)) throw new AssertionError("Unexpected upload count");
        if (game.searches != n
            || after.counts.size() != 3
            || after.counts.get("clog::{boss}::Abyssal Sire::Unsired") != qty[0]
            || after.counts.get("clog::{boss}::Zulrah::Magic fang") != qty[0])
          throw new AssertionError("Unexpected auto-sync counts");
      }
      panel.autoGate.opened(game.player, true);
      panel.autoGate.tick(game.player, true);
      AutoSyncGate.Opening cancelled = panel.autoGate.tick(game.player, true);
      edt(
          () -> {
            panel.autoStart(cancelled);
            ((JCheckBox) find(panel, "Auto-sync on open")).doClick(0);
            for (int i = 0; i < 5; i++) scan.tick();
            return null;
          });
      waitFor(panel, "Auto-sync cancelled.");
      if (store.automatic(member, game.player))
        throw new AssertionError("Consent survived revocation");
      panel.autoGate.closed();
      panel.autoGate.opened(game.player, true);
      for (int i = 0; i < 5; i++)
        if (panel.autoGate.tick(game.player, true) != null)
          throw new AssertionError("Auto-sync restarted");
      String secret = store.profile(member, game.player, false);
      client.collection(secret, client.sync(null), java.util.Map.of(), true);
      store.automatic(member, game.player, true);
      store.forgetProfile(member, game.player);
      if (store.automatic(member, game.player))
        throw new AssertionError("Consent survived deletion");
      System.out.println(
          "PASS: 215 IDs / 211 slots, saved opt-in with sidebar closed, automatic multi-boss"
              + " upload, repeat, cancellation, opt-out and deletion");
    } finally {
      edt(
          () -> {
            panel.close();
            return null;
          });
      worker.shutdownNow();
    }
  }

  public static void main(String[] args) throws Exception {
    if (!LogPanel.hostedBeta())
      throw new IllegalStateException("Expected the hosted beta destination.");
    JsonObject payload = new JsonObject();
    payload.addProperty("name", "Test Irons");
    String member = call("/v1/create", payload).get("member").getAsString();
    JsonObject manual = new JsonObject();
    manual.addProperty("revision", 0);
    manual.addProperty("boss", "Zulrah");
    manual.addProperty("value", 321);
    Request setup = new Request.Builder()
        .url(Website.ORIGIN + "/v1/manual")
        .header("Authorization", "Bearer " + member)
        .post(RequestBody.create(MediaType.get("application/json"), JSON.toJson(manual))).build();
    try (Response response = HTTP.newCall(setup).execute()) {
      if (!response.isSuccessful()) throw new AssertionError("KC fixture failed");
    }
    Filepath root = Filepath.Unchecked.getRooted(Files.createTempDirectory("gim"));
    LoginStore store = new LoginStore(() -> root);
    store.save(member);
    Website syncClient = new Website(HTTP, JSON, member);
    exerciseAuto(store, member, syncClient);
    Catalogue.Snapshot initial = syncClient.sync(null);
    if (!initial.collectionPreview || store.profile(member, 2468, false) != null)
      throw new AssertionError();
    String key = store.profile(member, 2468, true);
    if (!key.equals(store.profile(member, 2468, false))
        || key.equals(store.profile(member, 2469, true)))
      throw new AssertionError("Per-character key isolation");
    initial = checkAll(syncClient, initial, key);
    FullLog testLog = scan(initial.catalog, java.util.Map.of(12932, 3));
    Catalogue.Snapshot shared = syncClient.collection(key, initial, testLog.items, false);
    shared = syncClient.collection(key, shared, testLog.items, false);
    String fangKey = "clog::{boss}::Zulrah::Magic fang";
    if (shared.counts.get(fangKey) != 3) throw new AssertionError("Sync replay");
    String keyB = store.profile(member, 2469, true);
    String keyC = store.profile(member, 2470, true);
    shared = syncClient.collection(keyB, shared, testLog.items, false);
    shared = syncClient.collection(keyC, shared, testLog.items, false);
    if (shared.counts.get(fangKey) != 9 || !shared.atSyncMinimum.contains(fangKey))
      throw new AssertionError("Expected total of 9");
    ExecutorService worker = Executors.newSingleThreadExecutor();
    AsyncBufferedImage fang = new AsyncBufferedImage(null, 36, 32, BufferedImage.TYPE_INT_ARGB);
    LogPanel p =
        edt(
            () ->
                new LogPanel(
                    HTTP,
                    JSON,
                    worker,
                    store,
                    id ->
                        id == 12932
                            ? fang
                            : new AsyncBufferedImage(null, 36, 32, BufferedImage.TYPE_INT_ARGB)));
    try {
      edt(
          () -> {
            p.setSize(225, 650);
            p.onActivate();
            return null;
          });
      waitFor(p, "1 / 314");
      waitFor(p, "Credits & licences");
      searchFor(p, "Zulrah");
      edt(() -> {
        if (find(p, "  Group KC 321") == null || find(p, "Group KC ") != null
            || find(p, "First KC —") != null)
          throw new AssertionError("Group KC must be shown on the boss only");
        return null;
      });
      String syncedItem = " — Zulrah / Magic fang";
      hoverCount(p, 9, syncedItem);
      edt(
          () -> {
            JLabel number = (JLabel) find(p, "Owned ×9" + syncedItem);
            JLabel sprite = findImage(p, fang);
            if (!"9".equals(number.getText())
                || number.getToolTipText() != null
                || sprite == null
                || sprite.getToolTipText().contains("Member "))
              throw new AssertionError("Unexpected contributor detail");
            mouse(number, MouseEvent.MOUSE_ENTERED, 5);
            if (find(p, "Remove one" + syncedItem).isEnabled())
              throw new AssertionError("Synced minimum");
            return null;
          });
      Catalogue.Snapshot cleared = shared;
      for (String profile : new String[] {key, keyB, keyC})
        cleared = syncClient.collection(profile, cleared, java.util.Map.of(), true);
      if (cleared.counts.containsKey(fangKey) || !cleared.atSyncMinimum.isEmpty())
        throw new AssertionError("Removal");
      for (int i = 2468; i <= 2470; i++) store.forgetProfile(member, i);
      if (store.profile(member, 2468, false) != null) throw new AssertionError();
      click(p, "Refresh");
      waitFor(p, "0 / 314");
      searchFor(p, "");
      System.out.println("PASS: 3 + 3 + 3 shows only 9 in sidebar, repeat sync and removal");
      exerciseTargets(p, member);
      edt(
          () -> {
            ((JTextField) find(p, "search")).setText("Magic fang");
            return null;
          });
      edt(
          () -> {
            JLabel icon = findImage(p, fang);
            if (icon == null
                || !"Magic fang".equals(icon.getAccessibleContext().getAccessibleName()))
              throw new AssertionError("Wrong drop sprite");
            JButton box = (JButton) find(p, "Mark collected — Zulrah / Magic fang");
            if (!new Dimension(22, 22).equals(box.getPreferredSize()) || !box.getText().isEmpty())
              throw new AssertionError("Missing state must be empty");
            box.getModel().setRollover(true);
            if (!"✓".equals(box.getText())) throw new AssertionError("Missing hover mark");
            box.getModel().setRollover(false);
            if (!box.getText().isEmpty()) throw new AssertionError("Mark visible after exit");
            if (((JButton) find(p, "Zulrah")).getIcon() == null
                || BossPortrait.class.getResource("/bosses/zulrah.png") == null)
              throw new AssertionError("Missing boss icon");
            return null;
          });
      String selection = " — Zulrah / Magic fang";
      click(p, "Mark collected" + selection);
      waitFor(p, "Owned ×1" + selection);
      edt(
          () -> {
            if (findImage(p, fang) == null
                || find(p, "Mark collected" + selection) != null
                || !LogPanel.MINT.equals(find(p, "Owned ×1" + selection).getForeground()))
              throw new AssertionError("Owned counter layout");
            return null;
          });
      searchFor(p, "Zulrah");
      hoverCount(p, 1, selection);
      click(p, "Add one" + selection);
      hoverCount(p, 2, selection);
      waitFor(p, "First KC 321");
      waitFor(p, "Latest KC 321");
      System.out.println("PASS: group KC on boss only, first and latest drop KC preserved");
      click(p, "Remove one" + selection);
      hoverCount(p, 1, selection);
      click(p, "Remove one" + selection);
      waitFor(p, "Mark collected" + selection);
      waitFor(p, "0 / 314");
      click(p, "Mark collected" + selection);
      waitFor(p, "Owned ×1" + selection);
      System.out.println(
          "PASS: boss icon, aligned counters, hover in and out, 0 to 1 to 2 to 1 to 0 and recheck");
      JsonObject config = call("/admin/api/overview", new JsonObject());
      JsonObject draft = config.getAsJsonObject("live");
      draft.addProperty("announcement", "New boss available");
      JsonObject boss = draft.getAsJsonArray("bosses").get(0).getAsJsonObject().deepCopy();
      boss.addProperty("id", "new_" + UUID.randomUUID().toString().replace("-", ""));
      boss.addProperty("name", "Glass Sentinel");
      JsonObject item = boss.getAsJsonArray("drops").get(0).getAsJsonObject();
      item.addProperty("id", "new_" + UUID.randomUUID().toString().replace("-", ""));
      item.addProperty("name", "Amber shard");
      item.add("itemId", JsonNull.INSTANCE);
      JsonArray drops = new JsonArray();
      drops.add(item);
      boss.add("drops", drops);
      draft.getAsJsonArray("bosses").add(boss);
      JsonObject save = new JsonObject();
      save.add("catalog", draft);
      save.addProperty("revision", 0);
      call("/admin/api/save", save);
      JsonObject publish = new JsonObject();
      publish.addProperty("revision", 1);
      publish.addProperty("note", "New encounter");
      call("/admin/api/publish", publish);
      click(p, "Refresh");
      waitFor(p, "New boss available");
      waitFor(p, "1 / 315");
      edt(
          () -> {
            ((JTextField) find(p, "search")).setText("Amber shard");
            return null;
          });
      waitFor(p, "?");
      click(p, "Mark collected — Glass Sentinel / Amber shard");
      waitFor(p, "2 / 315");
      hoverCount(p, 1, " — Glass Sentinel / Amber shard");
      click(p, "Add one — Glass Sentinel / Amber shard");
      waitFor(p, "Owned ×2 — Glass Sentinel / Amber shard");
      click(p, "Undo");
      waitFor(p, "Owned ×1 — Glass Sentinel / Amber shard");
      click(p, "Sign out");
      waitFor(p, "Connect");
      waitFor(p, "Credits & licences");
      if (store.read() != null) throw new AssertionError("Login survived sign out");
      System.out.println(
          "PASS: restore, add, remote publication, notification, new item, duplicate, undo and sign"
              + " out");
    } finally {
      edt(
          () -> {
            p.close();
            return null;
          });
      worker.shutdownNow();
      root.deleteRecursively();
      HTTP.dispatcher().executorService().shutdown();
      HTTP.connectionPool().evictAll();
    }
  }
}
