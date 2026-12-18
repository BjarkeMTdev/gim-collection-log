package dk.bjarkemt.grouplog;

import com.google.gson.Gson;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.function.IntFunction;
import javax.swing.*;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.event.*;
import javax.swing.plaf.basic.BasicButtonUI;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.util.AsyncBufferedImage;
import net.runelite.client.util.LinkBrowser;
import okhttp3.OkHttpClient;

final class LogPanel extends PluginPanel {
  static final Color BG = new Color(0x1C1F23),
      GOLD = new Color(0xF5C974),
      MINT = new Color(0x86DFB5),
      BOX = new Color(0x292D33),
      SOFT = new Color(0x373D45),
      MUTED = new Color(0xB0B9C4),
      WHITE = new Color(0xF1F2F4);
  private FullLogScan scanner;
  private volatile int scanRequest;
  private Timer scanTimeout;
  private java.util.function.Consumer<Runnable> gameThread;
  private boolean disposed;
  private final JButton collection = button("Sync entire log", this::previewCollection);
  private final LoginStore store;
  private final ExecutorService worker;
  private final OkHttpClient http;
  private final Gson gson;
  private final IntFunction<AsyncBufferedImage> sprites;
  private final Map<String, Icon> portraits = new ConcurrentHashMap<>();
  private final JPanel rows = column();
  private final JScrollPane scroll = new JScrollPane(rows);
  private final JPasswordField password = new JPasswordField();
  private final JCheckBox remember = new JCheckBox("Remember on this device", false);
  private final JLabel note = label(" ", GOLD, 11),
      group = label("Connecting…", GOLD, 12),
      summary = label(" ", MUTED, 11);
  private final JTextField search =
      new JTextField() {
        @Override
        protected void paintComponent(Graphics g) {
          super.paintComponent(g);
          if (getText().isEmpty()) {
            g.setColor(MUTED);
            g.drawString(recentOnly ? "Recent loot" : "Find boss or item", 7, 19);
          }
        }
      };
  private final JButton refresh = button("", () -> sync(null)),
      exit = button("Sign out", () -> leave("Signed out.")),
      copy = button("Copy token", this::copy),
      web = button("Open on web", this::web),
      undo = button("Undo", this::reverse),
      target = button("", this::openTarget),
      pencil = button("", this::editTarget),
      clearTarget = button("Clear target", () -> chooseTarget("")),
      cancelTarget = button("Cancel", this::cancelTarget),
      recent = button("", this::recent);
  private final JPanel targetBar = line(27), targetActions = line(27);
  private final JLabel pickerTitle = label("Choose a group target", GOLD, 12);
  private String bossId, savedBoss, savedSearch;
  private boolean editingTarget, savedRecent;
  private int savedFilter;
  private final JTextArea news = new JTextArea();
  private final Set<String> expanded = new HashSet<>(), loot = new HashSet<>();
  private final JButton[] tabs = new JButton[3];
  private final Timer timer =
      new Timer(
          90000,
          e -> {
            if (!this.busy && this.pending == null && this.site != null) sync(null);
          });
  private Website site;
  private Catalogue.Snapshot data;
  private Website.Edit last, pending;
  private boolean checked, busy, stale, persist, active, recentOnly;
  private int filter;
  private static final int CHECK_SIZE = 22, STEP_WIDTH = 20;
  private static final Font COUNT_FONT = font(14).deriveFont(Font.BOLD);

  LogPanel(
      OkHttpClient http,
      Gson gson,
      ExecutorService worker,
      LoginStore store,
      IntFunction<AsyncBufferedImage> sprites) {
    super(false);
    this.http = http;
    this.gson = gson;
    this.worker = worker;
    this.store = store;
    this.sprites = sprites;
    autoBox.addActionListener(event -> changeAuto());
    autoBox.setForeground(MINT);
    autoBox.setFont(font(13));
    autoBox.setToolTipText("Read your full log and share matched items when you open it");
    setLayout(new BorderLayout());
    setBackground(BG);
    password.addActionListener(e -> join());
    password.getAccessibleContext().setAccessibleName("Member token");
    search.setFont(font(12));
    search.setForeground(WHITE);
    search.setBackground(BOX);
    search.setCaretColor(WHITE);
    search.setBorder(new EmptyBorder(4, 6, 4, 1));
    search.getAccessibleContext().setAccessibleName("Find boss or item");
    search
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              public void changedUpdate(DocumentEvent e) {
                changed();
              }

              public void removeUpdate(DocumentEvent e) {
                changed();
              }

              public void insertUpdate(DocumentEvent e) {
                changed();
              }

              private void changed() {
                bossId = null;
                recentOnly = false;
                render(true);
              }
            });
    setupTarget();
    refresh.setIcon(new Arrow());
    refresh.setDisabledIcon(refresh.getIcon());
    refresh.getAccessibleContext().setAccessibleName("Refresh");
    refresh.setToolTipText("Refresh group log");
    refresh.setPreferredSize(new Dimension(28, 26));
    refresh.setBorder(new EmptyBorder(4, 3, 0, 3));
    for (JButton b : new JButton[] {refresh, exit}) {
      b.setOpaque(false);
      b.setContentAreaFilled(false);
      b.setRolloverEnabled(true);
      b.setForeground(b == refresh ? WHITE : MUTED);
      b.getModel()
          .addChangeListener(
              e ->
                  b.setForeground(
                      b.getModel().isRollover()
                          ? (b == refresh ? MINT : GOLD)
                          : (b == refresh ? WHITE : MUTED)));
    }
    exit.setToolTipText("Sign out and forget the token on this device");
    exit.setBorder(new EmptyBorder(0, 3, 0, 3));
    web.setForeground(MINT);
    web.setToolTipText("Sign in with a one-use link valid for 60 seconds");
    copy.setToolTipText("Everyone with this token can edit your log");
    news.setEditable(false);
    news.setLineWrap(true);
    news.setWrapStyleWord(true);
    news.setFont(font(11));
    news.setForeground(GOLD);
    news.setBackground(BOX);
    news.setBorder(new EmptyBorder(5, 6, 5, 6));
    news.setAlignmentX(LEFT_ALIGNMENT);
    scroll.setBorder(new EmptyBorder(0, 7, 0, 4));
    scroll.setBackground(BG);
    scroll.getViewport().setBackground(BG);
    scroll.getVerticalScrollBar().setUnitIncrement(32);
    scroll.getVerticalScrollBar().setPreferredSize(new Dimension(9, 0));
    scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    login(" ");
  }

  private JButton creditsButton() {
    JButton link = button("Credits & licences", () -> Credits.show(this));
    link.setForeground(MINT);
    link.setContentAreaFilled(false);
    link.setOpaque(false);
    link.setToolTipText("View acknowledgements, image sources and licensing contact");
    return link;
  }

  private void login(String message) {
    removeAll();
    JPanel form = column();
    form.setBorder(new EmptyBorder(18, 12, 8, 12));
    form.add(label("GIM COLLECTION LOG", GOLD, 15));
    form.add(label("Join your group", WHITE, 18));
    space(form, 14);
    form.add(label("Member token", GOLD, 12));
    form.add(sized(password, 30));
    space(form, 6);
    remember.setSelected(false);
    remember.setOpaque(false);
    remember.setFont(font(12).deriveFont(Font.BOLD));
    remember.setForeground(WHITE);
    form.add(sized(remember, 25));
    for (String text :
        new String[] {
          "If checked, saves token as text.",
          "Uncheck on a shared computer.",
          " ",
          "The group service receives your",
          "IP for rate limiting, your member",
          "token and any edits you submit.",
          "No game login or player name.",
          "Sharing your log is optional."
        }) {
      form.add(label(text, MUTED, 11));
      space(form, 3);
    }
    JLabel domain = label("Group service · Cloudflare", GOLD, 11);
    domain.setToolTipText(Website.ORIGIN);
    form.add(domain);
    String address = Website.ORIGIN.substring(8);
    FontMetrics metrics = form.getFontMetrics(font(11));
    while (!address.isEmpty()) {
      int end = address.length();
      while (end > 1 && metrics.stringWidth(address.substring(0, end)) > 176) end--;
      JLabel part = label(address.substring(0, end), MUTED, 11);
      part.setToolTipText(Website.ORIGIN);
      form.add(part);
      address = address.substring(end);
    }
    space(form, 12);
    JButton connect = button("Connect", this::join);
    connect.setForeground(BG);
    connect.setBackground(GOLD);
    form.add(sized(connect, 29));
    space(form, 6);
    form.add(
        sized(
            button(
                "Create group in browser",
                () -> {
                  if (configured()) LinkBrowser.browse(Website.ORIGIN + "/#create");
                }),
            29));
    note.setText(message);
    form.add(note);
    add(form, BorderLayout.NORTH);
    add(creditsButton(), BorderLayout.SOUTH);
    revalidate();
    repaint();
  }

  private boolean configured() {
    if (trustedOrigin()) return true;
    note.setText("Check the service address.");
    return false;
  }

  private void join() {
    char[] chars = password.getPassword();
    String key = new String(chars).trim();
    Arrays.fill(chars, '\0');
    password.setText("");
    if (!key.matches(Website.MEMBER)) {
      note.setText(
          key.startsWith("gim_o_") ? "Keep the owner key private." : "Check the member token.");
      return;
    }
    if (configured()) connect(key, remember.isSelected());
  }

  private void connect(String key, boolean save) {
    site = new Website(http, gson, key);
    persist = save;
    checked = true;
    filter = 0;
    recentOnly = false;
    stale = true;
    removeAll();
    JPanel top = column();
    top.setBorder(new EmptyBorder(10, 9, 6, 9));
    JPanel bar = line(26);
    bar.add(label("Group log", GOLD, 17));
    JPanel controls = new JPanel(new BorderLayout(6, 0));
    controls.setOpaque(false);
    controls.add(refresh, BorderLayout.WEST);
    controls.add(exit, BorderLayout.EAST);
    JPanel rule = new JPanel();
    rule.setBackground(SOFT);
    rule.setPreferredSize(new Dimension(1, 14));
    JPanel gap = new JPanel(new GridBagLayout());
    gap.setOpaque(false);
    gap.add(rule);
    controls.add(gap);
    bar.add(controls, BorderLayout.EAST);
    top.add(bar);
    group.setText("Connecting…");
    group.setToolTipText(null);
    summary.setText(" ");
    JPanel team = line(24);
    team.add(group);
    top.add(team);
    top.add(summary);
    space(top, 4);
    JPanel links = line(27);
    links.setLayout(new GridLayout(1, 2, 4, 0));
    links.add(web);
    links.add(copy);
    top.add(links);
    collection.setVisible(false);
    collection.setForeground(MINT);
    top.add(sized(collection, 26));
    autoBox.setVisible(false);
    autoBox.setOpaque(false);
    top.add(sized(autoBox, 24));
    web.setEnabled(false);
    copy.setEnabled(false);
    space(top, 7);
    news.setVisible(false);
    top.add(news);
    JPanel finder = line(29);
    finder.add(search);
    finder.add(
        button(
            "×",
            () -> {
              expanded.clear();
              recentOnly = false;
              search.setText("");
              render(true);
            }),
        BorderLayout.EAST);
    top.add(finder);
    space(top, 6);
    JPanel filters = line(25);
    filters.setLayout(new GridLayout(1, 3, 3, 0));
    String[] names = {"All", "Missing", "Owned"};
    for (int i = 0; i < 3; i++) {
      int j = i;
      tabs[i] =
          button(
              names[i],
              () -> {
                filter = j;
                render(true);
              });
      filters.add(tabs[i]);
    }
    top.add(filters);
    targetBar.setVisible(false);
    pickerTitle.setVisible(false);
    targetActions.setVisible(false);
    recent.setVisible(false);
    top.add(targetBar);
    top.add(sized(pickerTitle, 24));
    top.add(targetActions);
    top.add(sized(recent, 27));
    recent.setHorizontalAlignment(SwingConstants.LEFT);
    recent.setForeground(MINT);
    add(top, BorderLayout.NORTH);
    add(scroll);
    JPanel footer = line(38);
    footer.setBorder(new EmptyBorder(5, 9, 5, 9));
    footer.add(note);
    footer.add(undo, BorderLayout.EAST);
    JPanel bottom = new JPanel(new BorderLayout());
    bottom.setBackground(BG);
    bottom.add(footer);
    bottom.add(creditsButton(), BorderLayout.SOUTH);
    add(bottom, BorderLayout.SOUTH);
    revalidate();
    repaint();
    sync(null);
  }

  void enableCollection(FullLogScan reader, java.util.function.Consumer<Runnable> thread) {
    scanner = reader;
    gameThread = thread;
  }

  private void previewCollection() {
    previewCollection(null);
  }

  private void previewCollection(AutoSyncGate.Opening opening) {
    if (site == null
        || data == null
        || !data.collectionPreview
        || busy
        || (stale && opening == null)
        || pending != null
        || editingTarget) return;
    Website session = site;
    Catalogue.Snapshot before = data;
    busy = true;
    collection.setEnabled(false);
    exit.setEnabled(false);
    refresh.setEnabled(false);
    note.setToolTipText(null);
    note.setText("Reading entire log…");
    collection.setText("Scanning… Keep log open");
    int request = ++scanRequest;
    scanTimeout =
        new Timer(
            20000,
            e -> {
              if (request != scanRequest || session != site) return;
              ++scanRequest;
              gameThread.accept(scanner::clear);
              collection.setText("Sync entire log");
              note.setText("Timed out. Reopen log.");
              finish();
            });
    scanTimeout.setRepeats(false);
    scanTimeout.start();
    gameThread.accept(
        () -> {
          if (request != scanRequest) return;
          if (opening != null
              && (!autoGate.allows(opening) || scanner.current() != opening.account)) {
            javax.swing.SwingUtilities.invokeLater(
                () -> {
                  if (request != scanRequest || session != site) return;
                  ++scanRequest;
                  scanTimeout.stop();
                  collection.setText("Sync entire log");
                  note.setText("Auto-sync cancelled.");
                  finish();
                });
            return;
          }
          scanner.start(
              before.catalog,
              log ->
                  SwingUtilities.invokeLater(
                      () -> {
                        if (request != scanRequest || session != site) return;
                        ++scanRequest;
                        scanTimeout.stop();
                        collection.setText("Sync entire log");
                        if (log.account == -1 || log.account == 0) {
                          note.setText(log.details);
                          finish();
                          return;
                        }
                        if (opening == null) review(session, before, log);
                        else autoResult(session, before, log, opening);
                      }));
        });
  }

  private void review(Website session, Catalogue.Snapshot before, FullLog log) {
    note.setText(log.complete ? "Review before sharing" : "Scan incomplete.");
    JTextArea detail = new JTextArea(log.details, log.items.isEmpty() ? 4 : 12, 44);
    detail.setFont(font(13));
    detail.setBackground(BG);
    detail.setForeground(WHITE);
    detail.setBorder(new EmptyBorder(10, 12, 10, 12));
    detail.setEditable(false);
    detail.setLineWrap(true);
    detail.setWrapStyleWord(true);
    detail.setCaretPosition(0);
    JLabel headline = label(log.heading, log.complete ? MINT : GOLD, 15);
    headline.setFont(headline.getFont().deriveFont(Font.BOLD));
    JPanel review = new JPanel(new BorderLayout(0, 7));
    review.setOpaque(false);
    review.add(headline, BorderLayout.NORTH);
    review.add(new JScrollPane(detail), BorderLayout.CENTER);
    boolean shareable = log.complete && !log.items.isEmpty();
    Object[] message = {
      "GIM Log · " + log.character + "  ·  " + before.group,
      review,
      shareable
          ? "Share all matched quantities at once. Unlisted items and manual counts stay intact."
          : "Nothing to share. Your group log is unchanged.",
      "Only group totals are visible. Separate counts prevent duplicate imports.",
      "Destination: " + Website.ORIGIN,
      "The service receives your IP, group token, item IDs, quantities, revisions and a random key.",
      "Your name and account ID stay local. Use one device per character. Five profiles per group.",
      "A random key is saved unencrypted on this device. Sign-out leaves synced data in place.",
      "Remove my sync deletes this character’s stored counts and local profile key.",
      "Stored on Cloudflare until removed or the group is deleted. Manual edits and exports remain."
    };
    String share = "Share all matches", delete = "Remove my sync", cancel = "Cancel";
    Object[] options =
        shareable ? new Object[] {share, delete, cancel} : new Object[] {delete, cancel};
    int choice =
        JOptionPane.showOptionDialog(
            this,
            message,
            "Full collection sync",
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            options,
            cancel);
    if (session != site) return;
    if (choice < 0 || options[choice] == cancel) {
      note.setText("No data shared.");
      finish();
      return;
    }
    boolean forget = options[choice] == delete;
    if (forget
        && JOptionPane.showOptionDialog(
                this,
                "Remove all synced items for " + log.character + " from " + before.group + "?",
                "Remove contribution",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                new Object[] {"Remove all items", cancel},
                cancel)
            != 0) {
      note.setText("Nothing removed.");
      finish();
      return;
    }
    if (session != site) return;
    note.setText(forget ? "Removing…" : "Sharing…");
    gameThread.accept(
        () -> {
          boolean same = scanner.current() == log.account;
          SwingUtilities.invokeLater(
              () -> {
                if (session != site) return;
                if (!same) {
                  note.setText("Account changed. Retry.");
                  finish();
                  return;
                }
                worker.execute(() -> submitLog(session, before, log, forget));
              });
        });
  }

  private void submitLog(Website session, Catalogue.Snapshot before, FullLog log, boolean forget) {
    submitLog(session, before, log, forget, null);
  }

  private void submitLog(
      Website session,
      Catalogue.Snapshot before,
      FullLog log,
      boolean forget,
      AutoSyncGate.Opening opening) {
    if (opening != null && (!autoGate.allows(opening) || !trustedOrigin())) {
      autoCancelled(session);
      return;
    }
    try {
      if (opening != null) {
        // Other members can change the group while the sidebar is collapsed.
        Catalogue.Snapshot current = session.sync(null);
        if (!current.collectionPreview || current.catalog.version != before.catalog.version)
          throw new Website.Conflict();
        before = current;
      }
      String secret = store.profile(session.memberToken(), log.account, !forget);
      if (secret == null) {
        SwingUtilities.invokeLater(
            () -> {
              if (session == site) {
                note.setText("No local profile key.");
                finish();
              }
            });
        return;
      }
      if (!forget && (!log.complete || log.items.isEmpty())) throw new IllegalStateException();
      if (opening != null
          && (!store.automatic(session.memberToken(), log.account)
              || observedAccount != log.account
              || !before.collectionPreview
              || forget
              || !autoGate.take(opening, log.account, log.complete, !log.items.isEmpty()))) {
        autoCancelled(session);
        return;
      }
      Catalogue.Snapshot next =
          opening == null
              ? session.collection(secret, before, log.items, forget)
              : session.automaticCollection(secret, before, log.items);
      if (forget) store.forgetProfile(session.memberToken(), log.account);
      SwingUtilities.invokeLater(
          () -> {
            if (session != site) return;
            data = next;
            if (forget) autoSession = null;
            last = null;
            stale = false;
            note.setText(forget ? "Sync removed." : "Log synced.");
            finish();
          });
    } catch (Exception e) {
      SwingUtilities.invokeLater(
          () -> {
            if (session != site) return;
            if (e instanceof Website.Revoked) {
              leave("Invalid or replaced token.");
              return;
            }
            stale = true;
            note.setText(
                e instanceof Website.Conflict
                    ? "Changed. Refresh first."
                    : e instanceof Website.ProfileLimit
                        ? "Group full · 5 profiles"
                        : "Sync failed. Refresh.");
            finish();
          });
    }
  }

  private void leave(String message) {
    try {
      store.forget(site.memberToken());
    } catch (Exception e) {
      message = "Could not clear local login.";
    }
    reset();
    login(message);
  }

  private void reset() {
    autoGate.disconnect();
    note.setToolTipText(null);
    autoSession = null;
    autoBox.setSelected(false);
    autoBox.setVisible(false);
    ++scanRequest;
    if (scanTimeout != null) scanTimeout.stop();
    if (gameThread != null) gameThread.accept(scanner::clear);
    collection.setText("Sync entire log");
    site = null;
    busy = false;
    data = null;
    pending = last = null;
    editingTarget = false;
    bossId = savedBoss = savedSearch = null;
    refresh.setEnabled(true);
    undo.setEnabled(true);
    expanded.clear();
    loot.clear();
    password.setText("");
    search.setText("");
    rows.removeAll();
    news.setText("");
  }

  void close() {
    disposed = true;
    onDeactivate();
    reset();
  }

  @Override
  public void onActivate() {
    active = true;
    timer.start();
    if (!checked && trustedOrigin()) {
      checked = true;
      try {
        String key = store.read();
        if (key != null) {
          connect(key, false);
          return;
        }
      } catch (Exception e) {
        note.setText("Could not read local login.");
      }
    }
    if (site != null && pending == null) sync(null);
  }

  @Override
  public void onDeactivate() {
    active = false;
    timer.stop();
  }

  private void copy() {
    if (site == null || data == null) return;
    try {
      Toolkit.getDefaultToolkit()
          .getSystemClipboard()
          .setContents(new StringSelection(site.memberToken()), null);
      note.setText("Copied · keep private");
    } catch (RuntimeException e) {
      note.setText("Clipboard unavailable");
    }
  }

  private void web() {
    Website session = site;
    web.setEnabled(false);
    worker.execute(
        () -> {
          try {
            String link = session.link();
            SwingUtilities.invokeLater(
                () -> {
                  if (site != session) return;
                  web.setEnabled(true);
                  try {
                    LinkBrowser.browse(link);
                  } catch (RuntimeException e) {
                    note.setText("Browser unavailable");
                  }
                });
          } catch (Exception e) {
            SwingUtilities.invokeLater(
                () -> {
                  if (site != session) return;
                  web.setEnabled(true);
                  if (e instanceof Website.Revoked) leave("Invalid or replaced token.");
                  else note.setText("Web login failed. Retry.");
                });
          }
        });
  }

  private void reverse() {
    if (pending != null) sync(pending);
    else if (last != null) sync(new Website.Edit(last.key, last.id));
  }

  private void sync(Website.Edit edit) {
    sync(edit, null);
  }

  // An empty string clears the group target. A null value leaves it untouched.
  private void sync(Website.Edit edit, String newTarget) {
    if (busy || site == null || editingTarget) return;
    Website session = site;
    String previous = newTarget == null ? null : data.target;
    pencil.setEnabled(false);
    if (data != null && !data.catalog.drops.containsKey(data.target)) target.setEnabled(false);
    busy = true;
    exit.setEnabled(false);
    refresh.setEnabled(false);
    undo.setVisible(false);
    note.setText(edit == null && newTarget == null ? "Updating…" : "Saving…");
    worker.execute(
        () -> {
          try {
            Catalogue.Snapshot result;
            boolean conflict = false;
            try {
              result =
                  newTarget == null
                      ? session.sync(edit)
                      : session.changeTarget(previous, newTarget);
            } catch (Website.Conflict e) {
              if (newTarget == null) throw e;
              // Another member changed it while the picker was open. Never replay over their
              // choice.
              conflict = true;
              result = session.sync(null);
            }
            // Decode packaged artwork on the worker, never from a network URL on the UI thread.
            for (Catalogue.Boss boss : result.catalog.bosses)
              if (boss.iconId == 0 && !portraits.containsKey(boss.id))
                portraits.put(boss.id, BossPortrait.load(boss.id));
            Catalogue.Snapshot next = result;
            boolean targetConflict = conflict;
            SwingUtilities.invokeLater(
                () -> {
                  if (session != site) return;
                  boolean initial = data == null;
                  data = next;
                  pending = null;
                  if (newTarget == null) last = edit != null && edit.isAddition() ? edit : null;
                  stale = false;
                  if (last != null) loot.remove(last.key);
                  loot.retainAll(data.catalog.drops.keySet());
                  if (loot.isEmpty()) recentOnly = false;
                  group.setText(next.group);
                  group.setToolTipText(next.group);
                  if (initial) {
                    copy.setEnabled(true);
                    web.setEnabled(true);
                  }
                  note.setText(
                      (edit == null ? "Updated " : "Saved ")
                          + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
                  if (newTarget != null) {
                    note.setText(
                        targetConflict
                            ? "Target changed elsewhere"
                            : newTarget.isEmpty() ? "Target cleared" : "Target saved");
                  }
                  if (initial && persist)
                    try {
                      store.save(site.memberToken());
                    } catch (Exception e) {
                      note.setText("Login not saved · session only");
                    }
                  finish();
                  if (newTarget != null && !newTarget.isEmpty() && !targetConflict) openTarget();
                });
          } catch (Exception e) {
            SwingUtilities.invokeLater(
                () -> {
                  if (session != site) return;
                  if (e instanceof Website.Revoked) {
                    leave("Invalid or replaced token.");
                    return;
                  }
                  stale = true;
                  last = null;
                  pending = e instanceof Website.Conflict ? null : edit;
                  note.setText(
                      newTarget != null
                          ? "Check target. Click refresh."
                          : e instanceof Website.Conflict
                              ? "Count changed. Click refresh."
                              : edit == null ? "Offline. Refresh to retry." : "Save unconfirmed.");
                  finish();
                });
          }
        });
  }

  private void finish() {
    busy = false;
    refresh.setEnabled(true);
    exit.setEnabled(true);
    undo.setText(pending == null ? "Undo" : "Retry");
    undo.setVisible(pending != null || last != null);
    if (active) timer.restart();
    render(false);
  }

  void loot(String source, List<String> names) {
    if (data == null) return;
    for (Catalogue.Boss b : data.catalog.bosses)
      if (b.source(source))
        for (Catalogue.Drop d : b.drops)
          for (String name : names)
            if (Catalogue.norm(d.name).equals(Catalogue.norm(name))) loot.add(d.key);
    shortcuts();
  }

  private void setupTarget() {
    targetBar.setLayout(new BorderLayout());
    target.setForeground(GOLD);
    target.setHorizontalAlignment(SwingConstants.LEFT);
    target.setBorder(new EmptyBorder(2, 6, 2, 0));
    targetBar.add(target);
    pencil.setPreferredSize(new Dimension(27, 27));
    pencil.setBorder(new EmptyBorder(0, 0, 0, 0));
    pencil.setToolTipText("Edit group target");
    pencil.getAccessibleContext().setAccessibleName("Edit group target");
    targetBar.add(pencil, BorderLayout.EAST);
    // Keep the hit area fixed so the icon stays reachable when crossing the row.
    Icon icon = new Pencil();
    Runnable reveal =
        () -> {
          boolean hover = pencil.getModel().isRollover();
          boolean show = hover || target.getModel().isRollover() || pencil.hasFocus();
          pencil.setIcon(show && pencil.isEnabled() ? icon : null);
          pencil.setForeground(hover ? WHITE : GOLD);
          pencil.setBackground(hover ? BOX : SOFT);
        };
    FocusAdapter focus =
        new FocusAdapter() {
          public void focusGained(FocusEvent e) {
            reveal.run();
          }

          public void focusLost(FocusEvent e) {
            reveal.run();
          }
        };
    for (JButton b : new JButton[] {target, pencil}) {
      b.setRolloverEnabled(true);
      b.getModel().addChangeListener(e -> reveal.run());
      if (b == pencil) b.addFocusListener(focus);
    }
    targetActions.setLayout(new GridLayout(1, 2, 3, 0));
    targetActions.add(clearTarget);
    targetActions.add(cancelTarget);
    clearTarget.setToolTipText("Remove the target for everyone");
    search.registerKeyboardAction(
        e -> cancelTarget(), KeyStroke.getKeyStroke("ESCAPE"), WHEN_FOCUSED);
  }

  private void shortcuts() {
    Catalogue.Drop d = data.catalog.drops.get(data.target);
    boolean writable = !busy && !stale && pending == null;
    targetBar.setVisible(!editingTarget);
    targetActions.setVisible(editingTarget);
    pickerTitle.setVisible(editingTarget);
    clearTarget.setEnabled(!data.target.isEmpty() && writable);
    pencil.setEnabled(writable);
    target.setEnabled(d != null || writable);
    target.setText(
        d != null
            ? "Target  ·  " + d.name
            : data.target.isEmpty() ? "Set group target" : "Replace archived target");
    target.setToolTipText(
        d == null ? "Choose a shared target" : "Open " + d.boss.name + " · " + d.name);
    recent.setText("Review recent loot  ·  " + loot.size());
    recent.setVisible(!editingTarget && !loot.isEmpty());
  }

  private void openTarget() {
    if (data == null) return;
    Catalogue.Drop d = data.catalog.drops.get(data.target);
    if (d == null) {
      editTarget();
      return;
    }
    filter = 0;
    recentOnly = false;
    search.setText(d.boss.name);
    // Filter by permanent boss ID, even when several encounters share a drop or a name prefix.
    bossId = d.boss.id;
    render(true);
  }

  private void editTarget() {
    if (data == null || busy || stale || pending != null || editingTarget) return;
    savedSearch = search.getText();
    savedBoss = bossId;
    savedRecent = recentOnly;
    savedFilter = filter;
    editingTarget = true;
    pencil.getModel().setRollover(false);
    target.getModel().setRollover(false);
    refresh.setEnabled(false);
    undo.setEnabled(false);
    recentOnly = false;
    bossId = null;
    filter = 0;
    search.setText("");
    render(true);
    search.requestFocusInWindow();
  }

  private void cancelTarget() {
    if (!editingTarget) return;
    editingTarget = false;
    refresh.setEnabled(true);
    undo.setEnabled(true);
    search.setText(savedSearch);
    bossId = savedBoss;
    recentOnly = savedRecent;
    filter = savedFilter;
    render(true);
  }

  private void chooseTarget(String key) {
    if (!editingTarget || busy || stale) return;
    cancelTarget();
    if (!key.equals(data.target)) sync(null, key);
  }

  private void recent() {
    filter = 0;
    search.setText("");
    recentOnly = true;
    render(true);
  }

  private void render(boolean reset) {
    if (data == null) return;
    collection.setVisible(gameThread != null && data.collectionPreview && !editingTarget);
    showAuto();
    collection.setEnabled(!stale && !busy && pending == null);
    collection.setToolTipText(
        "Open the Collection Log to scan all tabs using Search, then review before sharing");
    if (bossId != null && data.catalog.bosses.stream().noneMatch(b -> b.id.equals(bossId)))
      bossId = null;
    rows.removeAll();
    for (int i = 0; i < tabs.length; i++) {
      tabs[i].setBackground(i == filter ? GOLD : BOX);
      tabs[i].setForeground(i == filter ? BG : WHITE);
    }
    int owned = (int) data.counts.values().stream().filter(n -> n > 0).count(),
        size = data.catalog.drops.size();
    summary.setText(
        (stale ? "Stale · " : "")
            + owned
            + " / "
            + size
            + " collected   ·   "
            + (size - owned)
            + " missing");
    summary.setToolTipText("Catalogue v" + data.catalog.version);
    String announcement = data.catalog.announcement;
    news.setText(announcement);
    news.setVisible(!announcement.isEmpty());
    news.setSize(Math.max(180, getWidth() - 20), 1);
    news.setMaximumSize(new Dimension(1000, Math.min(110, news.getPreferredSize().height)));
    news.setToolTipText(announcement);
    shortcuts();
    String query = search.getText().trim();
    boolean forced = recentOnly || !query.isEmpty();
    // Give empty boxes and counts the same centre, including when a quantity has many digits.
    int largest = data.counts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
    int digits = getFontMetrics(COUNT_FONT).stringWidth(Integer.toString(largest)) + 4;
    int slotWidth = 2 * STEP_WIDTH + Math.max(CHECK_SIZE, digits + digits % 2);
    for (Catalogue.Boss b : data.catalog.bosses) {
      if (bossId != null && !b.id.equals(bossId)) continue;
      int found = 0;
      List<Catalogue.Drop> visible = new ArrayList<>();
      for (Catalogue.Drop d : b.drops) {
        boolean have = data.count(d) > 0;
        if (have) found++;
        if (filter == 1 && have || filter == 2 && !have) continue;
        if (bossId != null || (recentOnly ? loot.contains(d.key) : d.matches(query)))
          visible.add(d);
      }
      if (visible.isEmpty()) continue;
      boolean open = forced || expanded.contains(b.id);
      JPanel bar = line(35);
      bar.setBackground(BOX);
      JButton toggle =
          button(
              (forced ? "" : open ? "−  " : "+  ") + b.name,
              () -> {
                if (forced) {
                  recentOnly = false;
                  search.setText(b.name);
                } else if (!expanded.remove(b.id)) expanded.add(b.id);
                render(false);
              });
      toggle.setToolTipText(b.name);
      toggle.setHorizontalAlignment(SwingConstants.LEFT);
      toggle.setBackground(BOX);
      toggle.setBorder(new EmptyBorder(1, 5, 1, 2));
      toggle.setIconTextGap(7);
      if (b.iconId > 0) sprites.apply(b.iconId).addTo(toggle);
      else toggle.setIcon(portraits.get(b.id));
      if (toggle.getPreferredSize().width > 200) toggle.setFont(font(10).deriveFont(Font.BOLD));
      bar.add(toggle);
      rows.add(bar);
      JPanel effort = line(20);
      effort.setBackground(BOX);
      JLabel kc = label("  Group KC " + data.total.get(b.id), GOLD, 11);
      kc.setToolTipText("≈ estimate · + partial · — unknown. Set Group KC on the web.");
      effort.add(kc);
      effort.add(label(found + "/" + b.drops.size() + "  ", MUTED, 11), BorderLayout.EAST);
      rows.add(effort);
      if (open) for (Catalogue.Drop d : visible) row(b, d, slotWidth);
      space(rows, 3);
    }
    if (rows.getComponentCount() == 0) rows.add(label("No matching drops", MUTED, 12));
    rows.revalidate();
    rows.repaint();
    revalidate();
    repaint();
    if (reset) scroll.getVerticalScrollBar().setValue(0);
  }

  private static void addName(JPanel words, String text, int count, String description) {
    JLabel name = label(text, count == 0 ? MUTED : WHITE, 12);
    name.setToolTipText(description);
    words.add(name);
  }

  private void row(Catalogue.Boss b, Catalogue.Drop d, int slotWidth) {
    int n = data.count(d);
    JPanel words = column();
    String description = d.name + (d.itemId > 0 ? " · ID " + d.itemId : "");
    JLabel sprite = label(d.itemId > 0 ? "" : "?", MUTED, 14);
    sprite.setPreferredSize(new Dimension(36, 32));
    sprite.setHorizontalAlignment(SwingConstants.CENTER);
    sprite.setToolTipText(description);
    sprite.getAccessibleContext().setAccessibleName(d.name);
    if (d.itemId > 0) sprites.apply(d.itemId).addTo(sprite);

    // Keep multi-word names readable in the narrow sidebar. Use plain text for catalogue data.
    FontMetrics metrics = words.getFontMetrics(font(12));
    boolean counter = n > 0 && !editingTarget;
    int nameWidth = editingTarget ? 118 : 150;
    String line = "";
    for (String part : d.name.split(" +")) {
      String next = line.isEmpty() ? part : line + " " + part;
      if (!line.isEmpty() && metrics.stringWidth(next) > nameWidth) {
        addName(words, line, n, description);
        line = part;
      } else line = next;
    }
    addName(words, line, n, description);
    JPanel stats = column();
    String state = n == 0 ? "Missing" : "Owned ×" + n;
    String rate = d.rate.isBlank() ? "" : " · " + d.rate;
    if (counter) {
      // The counter displays the quantity. Use the remaining width for rate and KC.
      if (!d.rate.isBlank()) stats.add(label(d.rate, MUTED, 10));
    } else stats.add(label(state + rate, n == 0 ? MUTED : MINT, 10));
    if (n > 0 && !"—".equals(data.first.get(d.key)))
      stats.add(label("First KC " + data.first.get(d.key), GOLD, 11));
    if (n > 1 && !"—".equals(data.latest.get(d.key)))
      stats.add(label("Latest KC " + data.latest.get(d.key), MUTED, 11));
    stats.setAlignmentX(LEFT_ALIGNMENT);
    for (Component text : stats.getComponents())
      text.setMaximumSize(new Dimension(Integer.MAX_VALUE, text.getPreferredSize().height));
    if (editingTarget) {
      words.add(stats);
    } else {
      JPanel controls = counter ? quantity(d, n, slotWidth) : checkbox(d, slotWidth);
      JPanel detail = new JPanel(new BorderLayout(3, 0));
      detail.setOpaque(false);
      detail.setAlignmentX(LEFT_ALIGNMENT);
      detail.add(stats);
      if (stats.getPreferredSize().width + controls.getPreferredSize().width + 3 > 154) {
        // Long KC or rate text can occupy its own line. Keep the controls right-aligned.
        JPanel extra = new JPanel(new BorderLayout());
        extra.setOpaque(false);
        extra.add(controls, BorderLayout.EAST);
        detail.add(extra, BorderLayout.SOUTH);
      } else detail.add(controls, BorderLayout.EAST);
      words.add(detail);
    }
    // Give each label the full text column, including on scaled displays.
    for (Component text : words.getComponents())
      text.setMaximumSize(new Dimension(Integer.MAX_VALUE, text.getPreferredSize().height));
    int height = Math.max(54, words.getPreferredSize().height + 12);
    JPanel row = line(height);
    row.setMinimumSize(new Dimension(170, height));
    row.setBorder(new EmptyBorder(6, 1, 6, 9));
    row.add(sprite, BorderLayout.WEST);
    row.add(words);
    boolean current = d.key.equals(data.target);
    if (current)
      row.setBorder(
          BorderFactory.createCompoundBorder(
              BorderFactory.createMatteBorder(0, 2, 0, 0, GOLD), new EmptyBorder(6, 0, 6, 9)));
    if (editingTarget) {
      JComponent add;
      if (current) {
        JLabel selected = label("✓", GOLD, 15);
        selected.setHorizontalAlignment(SwingConstants.CENTER);
        add = selected;
      } else {
        add = button("Set", () -> chooseTarget(d.key));
        add.setForeground(GOLD);
        add.setEnabled(!busy && !stale);
      }
      add.setPreferredSize(new Dimension(31, 24));
      add.setBorder(new EmptyBorder(0, 0, 0, 0));
      String action = (current ? "Current target" : "Set target") + " — " + b.name + " / " + d.name;
      add.setToolTipText(action);
      add.getAccessibleContext().setAccessibleName(action);
      row.add(slot(31, 24, add), BorderLayout.EAST);
    }
    rows.add(row);
  }

  private static JPanel slot(int width, int height, JComponent... controls) {
    JPanel panel = new JPanel(new GridBagLayout());
    panel.setOpaque(false);
    panel.setPreferredSize(new Dimension(width, height));
    for (JComponent control : controls) panel.add(control);
    return panel;
  }

  private JPanel checkbox(Catalogue.Drop d, int slotWidth) {
    JButton box =
        button(
            "",
            () -> {
              if (!stale) sync(new Website.Edit(d.key, null));
            });
    box.setPreferredSize(new Dimension(CHECK_SIZE, CHECK_SIZE));
    box.setBackground(BOX);
    box.setForeground(GOLD);
    box.setFont(font(14).deriveFont(Font.BOLD));
    box.setRolloverEnabled(true);
    box.setEnabled(!stale && !busy);
    box.getModel()
        .addChangeListener(
            e -> {
              boolean hover = box.isEnabled() && box.getModel().isRollover();
              box.setText(hover ? "✓" : "");
              box.setBorder(
                  BorderFactory.createLineBorder(hover ? GOLD : new Color(0x68717B), 1, true));
            });
    box.setBorder(BorderFactory.createLineBorder(new Color(0x68717B), 1, true));
    String action = "Mark collected — " + d.boss.name + " / " + d.name;
    box.setToolTipText(action);
    box.getAccessibleContext().setAccessibleName(action);
    // Only the right half of the count column needs to be reserved for a missing item.
    int inset = (slotWidth - CHECK_SIZE) / 2;
    JPanel panel = slot(CHECK_SIZE + inset, CHECK_SIZE, box);
    panel.setBorder(new EmptyBorder(0, 0, 0, inset));
    return panel;
  }

  private JPanel quantity(Catalogue.Drop drop, int count, int slotWidth) {
    String item = " — " + drop.boss.name + " / " + drop.name;
    int revision = data.revisions.getOrDefault(drop.key, 0);
    JButton plus =
        button(
            "+",
            () -> {
              if (!stale) sync(new Website.Edit(drop.key, null));
            });
    JButton minus =
        button(
            "−",
            () -> {
              if (!stale) sync(Website.Edit.remove(drop.key, revision));
            });
    for (JButton b : new JButton[] {plus, minus}) {
      b.setPreferredSize(new Dimension(STEP_WIDTH, CHECK_SIZE));
      b.setBorder(new EmptyBorder(0, 0, 0, 0));
      b.setBackground(BOX);
      b.setFont(font(14).deriveFont(Font.BOLD));
      b.setEnabled(!stale && !busy && (b != plus || count < 999999999));
      String action = (b == plus ? "Add one" : "Remove one") + item;
      b.getAccessibleContext().setAccessibleName(action);
      b.setToolTipText(action);
    }
    JLabel value = label(Integer.toString(count), MINT, 14);
    value.setFont(COUNT_FONT);
    if (data.atSyncMinimum.contains(drop.key)) {
      minus.setEnabled(false);
      minus.setToolTipText("The group total cannot be lower than the synced copies");
    }
    value.setHorizontalAlignment(SwingConstants.CENTER);
    value.setPreferredSize(new Dimension(slotWidth - 2 * STEP_WIDTH, CHECK_SIZE));
    value.getAccessibleContext().setAccessibleName("Owned ×" + count + item);
    JPanel panel = slot(slotWidth, CHECK_SIZE, plus, value, minus);
    plus.setVisible(false);
    minus.setVisible(false);

    MouseAdapter hover =
        new MouseAdapter() {
          @Override
          public void mouseEntered(MouseEvent event) {
            plus.setVisible(true);
            minus.setVisible(true);
          }

          @Override
          public void mouseExited(MouseEvent event) {
            // Moving between the number and either button stays inside one hover area.
            Point p = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), panel);
            if (!panel.contains(p)) {
              plus.setVisible(false);
              minus.setVisible(false);
            }
          }
        };
    for (JComponent c : new JComponent[] {panel, plus, value, minus}) c.addMouseListener(hover);
    return panel;
  }

  private static Font font(int size) {
    return new Font(Font.SANS_SERIF, size >= 15 ? Font.BOLD : Font.PLAIN, size);
  }

  private static void space(JPanel p, int height) {
    p.add(Box.createVerticalStrut(height));
  }

  private static JPanel column() {
    JPanel p = new JPanel();
    p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
    p.setBackground(BG);
    return p;
  }

  private static <T extends JComponent> T sized(T c, int height) {
    c.setAlignmentX(LEFT_ALIGNMENT);
    c.setPreferredSize(new Dimension(190, height));
    c.setMaximumSize(new Dimension(1000, height));
    return c;
  }

  private static JPanel line(int height) {
    JPanel p = new JPanel(new BorderLayout(3, 0));
    p.setBackground(BG);
    return sized(p, height);
  }

  private static JLabel label(String value, Color color, int size) {
    JLabel l = new JLabel();
    l.putClientProperty("html.disable", true);
    l.setText(value);
    l.setForeground(color);
    l.setFont(font(size));
    l.setAlignmentX(LEFT_ALIGNMENT);
    return l;
  }

  private static JButton button(String name, Runnable action) {
    JButton b = new JButton();
    b.putClientProperty("html.disable", true);
    b.setText(name);
    b.setUI(
        new BasicButtonUI() {
          @Override
          protected void paintFocus(
              Graphics g, AbstractButton c, Rectangle view, Rectangle text, Rectangle icon) {
            g.setColor(GOLD);
            g.drawRoundRect(0, 0, c.getWidth() - 1, c.getHeight() - 1, 5, 5);
          }
        });
    b.setFont(font(11).deriveFont(Font.BOLD));
    b.setBorder(new EmptyBorder(3, 6, 3, 6));
    b.setOpaque(true);
    b.setBackground(SOFT);
    b.setForeground(WHITE);
    b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    b.addActionListener(e -> action.run());
    return b;
  }

  private static final class Pencil implements Icon {
    public int getIconWidth() {
      return 16;
    }

    public int getIconHeight() {
      return 16;
    }

    public void paintIcon(Component c, Graphics graphics, int x, int y) {
      Graphics2D g = (Graphics2D) graphics.create();
      g.translate(x, y);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setColor(c.getForeground());
      g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.drawPolygon(new int[] {2, 3, 11, 14, 6}, new int[] {14, 10, 2, 5, 13}, 5);
      g.drawLine(9, 4, 12, 7);
      g.dispose();
    }
  }

  private static final class Arrow implements Icon {
    public int getIconWidth() {
      return 18;
    }

    public int getIconHeight() {
      return 18;
    }

    public void paintIcon(Component c, Graphics graphics, int x, int y) {
      Graphics2D g = (Graphics2D) graphics.create();
      g.translate(x, y);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setColor(c.isEnabled() ? c.getForeground() : SOFT);
      g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.drawArc(2, 2, 14, 14, -38, -304);
      g.drawPolyline(new int[] {11, 16, 16}, new int[] {7, 7, 2}, 3);
      g.dispose();
    }
  }

  final AutoSyncGate autoGate = new AutoSyncGate();
  volatile long observedAccount;
  private long autoId;
  private String autoName = "";
  private Website autoSession;
  private final javax.swing.JCheckBox autoBox = new javax.swing.JCheckBox("Auto-sync on open");

  void autoPlayer(long id, String name) {
    if (disposed || observedAccount != id) return;
    autoId = id;
    autoName = name == null ? "" : name;
    // Restore in the background only when this character chose both saved login and auto-sync.
    if (!checked && site == null && trustedOrigin() && AutoSyncGate.valid(id)) {
      try {
        String key = store.read();
        if (key != null && store.automatic(key, id)) connect(key, false);
      } catch (java.io.IOException ex) {
        note.setText("Check saved login.");
      }
    }
    autoSession = null;
    showAuto();
  }

  static boolean trustedOrigin() {
    return "https://gim-log.dev".equals(Website.ORIGIN);
  }

  private void showAuto() {
    boolean visible =
        gameThread != null && site != null && data != null && data.collectionPreview && trustedOrigin();
    autoBox.setVisible(visible && !editingTarget);
    boolean available = visible && AutoSyncGate.valid(autoId) && observedAccount == autoId;
    autoBox.setEnabled(available);
    if (!available) {
      autoSession = null;
      autoBox.setSelected(false);
      autoGate.configure(0, false);
    } else if (autoSession != site) {
      autoSession = site;
      boolean allowed = false;
      try {
        allowed = store.automatic(site.memberToken(), autoId);
      } catch (Exception e) {
        note.setText("Auto-sync off. Cannot read preference.");
      }
      autoBox.setSelected(allowed);
      autoGate.configure(autoId, allowed);
    }
  }

  private void changeAuto() {
    Website session = autoSession;
    long id = autoId;
    boolean enable = autoBox.isSelected();
    autoBox.setSelected(false);
    autoGate.configure(0, false);
    if (session == null || site != session || id != observedAccount || !trustedOrigin()) return;
    if (enable) {
      String message =
          "Turn on auto-sync for "
              + autoName
              + " in "
              + data.group
              + "?\n"
              + "On each future opening of your Collection Log, the plugin uses Search to read all"
              + " pages.\n"
              + "The log may switch to Search. It won't open or close the log for you.\n\n"
              + "Cloudflare destination\n"
              + Website.ORIGIN
              + "\nThe service receives your "
              + "group token, random profile key, revisions, matched IDs and counts. It sees your"
              + " IP.\n"
              + "After a full sync, unchanged matches can be skipped during this connection.\n"
              + "Your character name and account ID stay local. The group sees item totals only.\n"
              + "The server stores separate counts until removed or the group is deleted.\n"
              + "Your profile key stays unencrypted on this device. Five profiles per group.\n"
              + "Sign-out keeps your synced data. Changes in totals may reveal individual drops.\n\n"
              + "This device remembers the choice for this character and token. Use one device per"
              + " character.\n"
              + "Uncheck to stop future transfers. A request already sent can finish.\n"
              + "To delete synced counts use Sync entire log, then Remove my sync.\n"
              + "You can keep using manual sync without enabling this.";
      Object[] options = {"Enable auto-sync", "Cancel"};
      int answer =
          javax.swing.JOptionPane.showOptionDialog(
              autoBox,
              message,
              "GIM Log · Auto-sync",
              javax.swing.JOptionPane.OK_CANCEL_OPTION,
              javax.swing.JOptionPane.QUESTION_MESSAGE,
              null,
              options,
              options[1]);
      if (answer != 0
          || autoSession != session
          || site != session
          || id != observedAccount
          || id != autoId
          || !autoBox.isEnabled()) return;
    }
    try {
      store.automatic(session.memberToken(), id, enable);
      autoBox.setSelected(enable);
      autoGate.configure(id, enable);
      note.setText(enable ? "Ready. Reopen your log." : "Auto-sync off.");
    } catch (Exception e) {
      note.setText("Off for now. Preference not saved.");
      javax.swing.JOptionPane.showMessageDialog(
          autoBox,
          "Auto-sync is off for this session. The previous setting may return on reconnect.\n"
              + "Check the plugin directory permissions and try again.");
    }
  }

  void autoStart(AutoSyncGate.Opening opening) {
    if (!autoGate.allows(opening)
        || !trustedOrigin()
        || !autoBox.isSelected()
        || autoSession != site
        || observedAccount != opening.account) return;
    if (busy || pending != null || editingTarget) {
      note.setText("Busy. Reopen your log.");
      return;
    }
    previewCollection(opening);
  }

  private void autoResult(
      Website session, Catalogue.Snapshot before, FullLog log, AutoSyncGate.Opening opening) {
    if (!autoGate.allows(opening) || log.account != opening.account) {
      note.setText("Auto-sync cancelled.");
      finish();
      return;
    }
    if (!log.complete || log.items.isEmpty()) {
      note.setText(log.complete ? "No matches to sync." : "Scan stopped. Reopen log.");
      note.setToolTipText(log.details);
      finish();
      return;
    }
    gameThread.accept(
        () -> {
          boolean validPlayer = scanner.current() == opening.account && autoGate.allows(opening);
          javax.swing.SwingUtilities.invokeLater(
              () -> {
                if (site != session) return;
                if (!validPlayer || !autoGate.allows(opening) || !autoBox.isSelected()) {
                  note.setText("Auto-sync cancelled.");
                  finish();
                  return;
                }
                note.setText("Syncing group totals…");
                worker.execute(() -> submitLog(session, before, log, false, opening));
              });
        });
  }

  private void autoCancelled(Website session) {
    javax.swing.SwingUtilities.invokeLater(
        () -> {
          if (site == session) {
            note.setText("Auto-sync cancelled.");
            finish();
          }
        });
  }
}
