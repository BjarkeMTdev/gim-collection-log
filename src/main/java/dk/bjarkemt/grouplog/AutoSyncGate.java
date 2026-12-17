package dk.bjarkemt.grouplog;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/** One opening, one attempt. Network and Swing work always run outside this lock. */
final class AutoSyncGate {
  static final class Opening {
    final long account;

    private Opening(long account) {
      this.account = account;
    }
  }

  private long account;
  private boolean enabled;
  private boolean open;
  private int ticks;
  private Opening current;

  static boolean valid(long id) {
    return id != 0 && id != -1;
  }

  static String key(String origin, String member, long id) {
    if (!valid(id) || member == null || member.isEmpty()) throw new IllegalArgumentException();
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(
                  ("gim-auto-v1\n" + origin + "\n" + id + "\n" + member)
                      .getBytes(StandardCharsets.UTF_8));
      return "auto-v1-" + Base64.getUrlEncoder().withoutPadding().encodeToString(digest) + ".txt";
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized void configure(long id, boolean allow) {
    current = null;
    account = id;
    enabled = valid(id) && allow;
  }

  synchronized void opened(long id, boolean own) {
    if (open) return;
    open = true;
    ticks = 0;
    current = enabled && id == account && own ? new Opening(id) : null;
  }

  synchronized void closed() {
    current = null;
    open = false;
  }

  synchronized void disconnect() {
    closed();
    configure(0, false);
  }

  synchronized Opening tick(long id, boolean own) {
    if (!own || id != account) current = null;
    return current != null && ++ticks == 2 ? current : null;
  }

  synchronized boolean allows(Opening job) {
    return job != null && job == current && enabled && job.account == account;
  }

  synchronized boolean take(Opening job, long id, boolean complete, boolean nonempty) {
    if (!allows(job)) return false;
    current = null;
    return job.account == id && complete && nonempty;
  }
}
