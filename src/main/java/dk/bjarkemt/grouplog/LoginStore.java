package dk.bjarkemt.grouplog;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.StandardCopyOption;
import net.runelite.client.util.Filepath;

final class LoginStore {
  interface Directory {
    Filepath get() throws IOException;
  }

  private final Directory dir;

  LoginStore(Directory dir) {
    this.dir = dir;
  }

  String read() throws IOException {
    Filepath file = dir.get().joinSegment("hosted-member.txt");
    if (!file.exists()) return null;
    if (file.size() > 512) throw new IOException("Invalid login file");
    try (BufferedReader reader = file.openBufferedReader()) {
      if (!Website.ORIGIN.equals(reader.readLine())) return null;
      String value = reader.readLine();
      if (value == null || !value.matches(Website.MEMBER) || reader.readLine() != null)
        throw new IOException("Invalid login");
      return value;
    }
  }

  void save(String value) throws IOException {
    if (!value.matches(Website.MEMBER)) throw new IllegalArgumentException();
    Filepath root = dir.get();
    root.createDirectories();
    Filepath tmp = root.createTempFile("gim-", ".tmp");
    try {
      tmp.write(Website.ORIGIN + "\n" + value);
      tmp.moveTo(root.joinSegment("hosted-member.txt"), StandardCopyOption.REPLACE_EXISTING);
    } finally {
      tmp.deleteIfExists();
    }
  }

  // No account hash or username leaves this device. The file name is local only.
  private Filepath profileFile(String member, long account) throws IOException {
    if (account == 0 || account == -1 || !member.matches(Website.MEMBER)) throw new IOException();
    try {
      // Both hostnames use the original Worker storage. Keep the existing per-character
      // profile, but scope remembered credentials and automatic consent to the actual origin.
      String scope = "https://gim-log-staging.gim-collection-logbjarkemtworkersdev.workers.dev" + "/" + member.substring(6, 38) + "/" + account;
      byte[] digest =
          java.security.MessageDigest.getInstance("SHA-256")
              .digest(scope.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return dir.get().joinSegment("profile-" + hex(digest) + ".txt");
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IOException(e);
    }
  }

  private static String hex(byte[] bytes) {
    StringBuilder s = new StringBuilder();
    for (byte b : bytes) s.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
    return s.toString();
  }

  synchronized String profile(String member, long account, boolean create) throws IOException {
    Filepath f = profileFile(member, account);
    if (!f.exists()) {
      if (!create) return null;
      dir.get().createDirectories();
      byte[] random = new byte[32];
      new java.security.SecureRandom().nextBytes(random);
      f.write(
          hex(random),
          java.nio.file.StandardOpenOption.CREATE_NEW,
          java.nio.file.StandardOpenOption.WRITE);
    }
    if (f.size() != 64) throw new IOException();
    try (BufferedReader r = f.openBufferedReader()) {
      String secret = r.readLine();
      if (secret == null || !secret.matches("[a-f0-9]{64}")) throw new IOException();
      return secret;
    }
  }

  synchronized void forgetProfile(String member, long account) throws IOException {
    automatic(member, account, false);
    profileFile(member, account).deleteIfExists();
  }

  void forget(String key) throws IOException {
    if (key.equals(read())) dir.get().joinSegment("hosted-member.txt").deleteIfExists();
  }

  private net.runelite.client.util.Filepath autoFile(String member, long account)
      throws java.io.IOException {
    return dir.get().joinSegment(AutoSyncGate.key("hosted-consent-v1/" + Website.ORIGIN, member, account));
  }

  synchronized boolean automatic(String member, long account) throws java.io.IOException {
    net.runelite.client.util.Filepath marker = autoFile(member, account);
    if (!marker.isFile() || marker.size() != 3) return false;
    try (java.io.BufferedReader reader = marker.openBufferedReader()) {
      return "yes".equals(reader.readLine());
    }
  }

  synchronized void automatic(String member, long account, boolean enabled)
      throws java.io.IOException {
    if (enabled) {
      dir.get().createDirectories();
      autoFile(member, account).write("yes");
    } else {
      autoFile(member, account).deleteIfExists();
    }
  }
}
