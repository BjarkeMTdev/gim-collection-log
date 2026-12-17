package dk.bjarkemt.grouplog;

import static org.junit.Assert.*;

import org.junit.Test;

public class AutoSyncGateTest {
  private final AutoSyncGate gate = new AutoSyncGate();

  private AutoSyncGate.Opening start() {
    gate.configure(42, true);
    gate.opened(42, true);
    assertNull(gate.tick(42, true));
    AutoSyncGate.Opening result = gate.tick(42, true);
    assertNotNull(result);
    return result;
  }

  @Test
  public void offByDefault() {
    gate.opened(42, true);
    for (int i = 0; i < 10; i++) assertNull(gate.tick(42, true));
    gate.configure(42, true);
    assertNull(gate.tick(42, true));
    assertNull(gate.tick(42, true));
  }

  @Test
  public void onePerOpening() {
    AutoSyncGate.Opening job = start();
    assertTrue(gate.take(job, 42, true, true));
    assertFalse(gate.take(job, 42, true, true));
    gate.opened(42, true);
    for (int i = 0; i < 10; i++) assertNull(gate.tick(42, true));
    gate.closed();
    gate.opened(42, true);
    assertNull(gate.tick(42, true));
    assertTrue(gate.take(gate.tick(42, true), 42, true, true));
  }

  @Test
  public void noOtherPlayersBook() {
    gate.configure(42, true);
    gate.opened(42, false);
    assertNull(gate.tick(42, true));
    assertNull(gate.tick(42, true));
    gate.closed();
    AutoSyncGate.Opening job = start();
    gate.tick(42, false);
    assertFalse(gate.take(job, 42, true, true));
  }

  @Test
  public void invalidPlayers() {
    for (long id : new long[] {0, -1}) {
      gate.configure(id, true);
      gate.opened(id, true);
      assertNull(gate.tick(id, true));
      assertNull(gate.tick(id, true));
      gate.closed();
    }
  }

  @Test
  public void noPartialOrEmpty() {
    assertFalse(gate.take(start(), 42, false, true));
    gate.closed();
    assertFalse(gate.take(start(), 42, true, false));
  }

  @Test
  public void wrongPlayer() {
    assertFalse(gate.take(start(), 88, true, true));
    gate.closed();
    AutoSyncGate.Opening job = start();
    gate.tick(88, true);
    assertFalse(gate.take(job, 42, true, true));
  }

  @Test
  public void disableCancelsEvenIfReenabled() {
    AutoSyncGate.Opening job = start();
    gate.configure(42, false);
    gate.configure(42, true);
    assertFalse(gate.take(job, 42, true, true));
  }

  @Test
  public void logoutCancels() {
    AutoSyncGate.Opening job = start();
    gate.disconnect();
    assertFalse(gate.take(job, 42, true, true));
    gate.opened(42, true);
    assertNull(gate.tick(42, true));
    assertNull(gate.tick(42, true));
  }

  @Test
  public void reopenedCannotUseOldCallback() {
    AutoSyncGate.Opening job = start();
    gate.closed();
    AutoSyncGate.Opening other = start();
    assertFalse(gate.take(job, 42, true, true));
    assertTrue(gate.take(other, 42, true, true));
  }

  @Test
  public void isolatedPermission() {
    String key = AutoSyncGate.key("localhost", "different-123", 42);
    assertEquals(key, AutoSyncGate.key("localhost", "different-123", 42));
    assertFalse(key.contains("different-123"));
    assertNotEquals(key, AutoSyncGate.key("host", "different-123", 42));
    assertNotEquals(key, AutoSyncGate.key("localhost", "other", 42));
    assertNotEquals(key, AutoSyncGate.key("localhost", "different-123", 43));
  }
}
