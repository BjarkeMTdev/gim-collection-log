package dk.bjarkemt.grouplog;

import com.google.gson.Gson;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.concurrent.ScheduledExecutorService;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStack;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.loottracker.LootReceived;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import okhttp3.OkHttpClient;

@PluginDescriptor(
    internalName = "gim-collection-log",
    name = "GIM Collection Log",
    description =
        "Shared collection log. Connecting sends IP, token, edits and opted-in log data to an"
            + " external service.",
    tags = {"gim", "ironman", "collection", "boss", "loot"})
public final class GroupLogPlugin extends Plugin {
  @Inject private Client client;
  @Inject private ClientThread clientThread;
  @Inject private ClientToolbar toolbar;
  @Inject private ItemManager items;
  @Inject private Gson gson;
  @Inject private OkHttpClient http;
  @Inject private ScheduledExecutorService executor;
  private NavigationButton button;
  private volatile LogPanel panel;
  private volatile FullLogScan scanner;

  @Override
  protected void startUp() {
    panel =
        new LogPanel(
            http, gson, executor, new LoginStore(this::getPluginDirectory), items::getImage);
    scanner = new FullLogScan(FullLogScan.runeLite(client));
    panel.enableCollection(scanner, clientThread::invokeLater);
    BufferedImage icon = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = icon.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(LogPanel.GOLD);
    g.fillRoundRect(2, 1, 16, 18, 4, 4);
    g.setColor(LogPanel.BG);
    g.fillRect(5, 3, 11, 14);
    g.setColor(LogPanel.MINT);
    g.setStroke(new BasicStroke(2));
    g.drawPolyline(new int[] {6, 9, 14}, new int[] {10, 13, 7}, 3);
    g.dispose();
    button =
        NavigationButton.builder()
            .tooltip("GIM Collection Log")
            .priority(7)
            .icon(icon)
            .panel(panel)
            .build();
    toolbar.addNavigation(button);
  }

  @Override
  protected void shutDown() {
    LogPanel old = panel;
    panel = null;
    FullLogScan oldScan = scanner;
    scanner = null;
    if (oldScan != null) clientThread.invokeLater(oldScan::clear);
    toolbar.removeNavigation(button);
    old.close();
  }

  @Subscribe
  public void onScriptPreFired(ScriptPreFired event) {
    FullLogScan scan = scanner;
    if (scan == null || !scan.active() || event.getScriptId() != FullLogScan.ITEM_SCRIPT) return;
    scan.script(
        event.getScriptId(),
        event.getScriptEvent() == null ? null : event.getScriptEvent().getArguments());
  }

  @Subscribe
  public void onGameTick(GameTick event) {
    updateAutoSync();
    FullLogScan scan = scanner;
    if (scan != null) scan.tick();
  }

  @Subscribe
  public void onGameStateChanged(GameStateChanged event) {
    LogPanel view = panel;
    if (view != null && event.getGameState() != GameState.LOGGED_IN) {
      view.autoGate.disconnect();
      view.observedAccount = 0;
      javax.swing.SwingUtilities.invokeLater(() -> view.autoPlayer(0, ""));
    }
    FullLogScan scan = scanner;
    if (scan != null && event.getGameState() != GameState.LOGGED_IN) scan.interrupt();
  }

  @Subscribe
  public void onWidgetClosed(WidgetClosed event) {
    LogPanel view = panel;
    if (view != null && event.getGroupId() == InterfaceID.COLLECTION) view.autoGate.closed();
    FullLogScan scan = scanner;
    if (scan != null && event.getGroupId() == InterfaceID.COLLECTION)
      scan.fail("Collection Log closed. Keep it open until scanning finishes.");
  }

  @Subscribe
  public void onLootReceived(LootReceived event) {
    LogPanel current = panel;
    if (current == null || event.getItems() == null || event.getName() == null) return;
    String source = event.getName();
    ArrayList<String> names = new ArrayList<>();
    for (ItemStack item : event.getItems()) {
      String name = items.getItemComposition(item.getId()).getName();
      if (name != null) names.add(name);
    }
    SwingUtilities.invokeLater(
        () -> {
          if (panel == current) current.loot(source, names);
        });
  }

  private boolean viewingOwnCollection() {
    return client.getGameState() == net.runelite.api.GameState.LOGGED_IN
        && client.getVarbitValue(net.runelite.api.gameval.VarbitID.COLLECTION_POH_HOST_BOOK_OPEN)
            == 0;
  }

  @Subscribe
  public void onWidgetLoaded(net.runelite.api.events.WidgetLoaded event) {
    LogPanel view = panel;
    FullLogScan reader = scanner;
    if (view != null && reader != null && event.getGroupId() == InterfaceID.COLLECTION) {
      view.autoGate.opened(reader.current(), viewingOwnCollection());
    }
  }

  @Subscribe
  public void onVarbitChanged(net.runelite.api.events.VarbitChanged event) {
    LogPanel view = panel;
    if (view != null
        && event.getVarbitId() == net.runelite.api.gameval.VarbitID.COLLECTION_POH_HOST_BOOK_OPEN
        && !viewingOwnCollection()) {
      view.autoGate.closed();
      FullLogScan scan = scanner;
      if (scan != null) scan.fail("Open your own Collection Log.");
    }
  }

  private void updateAutoSync() {
    LogPanel view = panel;
    FullLogScan reader = scanner;
    if (view == null || reader == null) return;
    long id = reader.current();
    if (id != view.observedAccount) {
      view.autoGate.disconnect();
      view.observedAccount = id;
      String name = client.getLocalPlayer() == null ? "" : client.getLocalPlayer().getName();
      javax.swing.SwingUtilities.invokeLater(() -> view.autoPlayer(id, name));
    }
    AutoSyncGate.Opening opening = view.autoGate.tick(id, viewingOwnCollection());
    if (opening != null) javax.swing.SwingUtilities.invokeLater(() -> view.autoStart(opening));
  }
}
