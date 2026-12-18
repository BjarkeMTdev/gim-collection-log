package dk.bjarkemt.grouplog;

import static org.junit.Assert.*;
import com.google.gson.Gson;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.client.util.Filepath;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import org.junit.Test;

public class HostedBetaTest {
  @Test public void noticesArePackagedAndAvailableOffline() throws Exception {
    javax.swing.SwingUtilities.invokeAndWait(() -> {
      javax.swing.JPanel panel = Credits.content();
      javax.swing.JTabbedPane tabs = (javax.swing.JTabbedPane) panel.getComponent(0);
      assertEquals(3, tabs.getTabCount());
      String[] expected = {"Jagex Limited", "Ruben Amendoeira", "Tempoross_icon.png"};
      for (int i = 0; i < expected.length; i++) {
        javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) tabs.getComponentAt(i);
        javax.swing.JTextArea page = (javax.swing.JTextArea) scroll.getViewport().getView();
        assertTrue(page.getText().contains(expected[i]));
        assertFalse(page.isEditable());
      }
      javax.swing.JPanel footer = (javax.swing.JPanel) panel.getComponent(1);
      assertEquals("dev@bjarkemt.dk", ((javax.swing.JTextField) footer.getComponent(1)).getText());
    });
  }

  private static final String MEMBER = "gim_m_" + "a".repeat(32) + "." + "b".repeat(43);

  @Test public void existingLoginAndConsentStaySeparate() throws Exception {
    Filepath root = Filepath.Unchecked.getRooted(Files.createTempDirectory("gim-preview"));
    LoginStore store = new LoginStore(() -> root);
    root.joinSegment("member.txt").write("http://127.0.0.1:8790\n" + MEMBER);
    root.joinSegment(AutoSyncGate.key("http://127.0.0.1:8790", MEMBER, 123)).write("yes");
    assertNull(store.read());
    assertFalse(store.automatic(MEMBER, 123));
    store.save(MEMBER);
    store.automatic(MEMBER, 123, true);
    LoginStore restored = new LoginStore(() -> root);
    assertTrue(restored.automatic(MEMBER, 123));
    assertFalse(restored.automatic(MEMBER, 124));
    String rotated = MEMBER.substring(0, MEMBER.length()-1) + "c";
    assertFalse(restored.automatic(rotated, 123));
    assertEquals(restored.profile(MEMBER,123,true), restored.profile(rotated,123,false));
    restored.forgetProfile(MEMBER,123);
    assertFalse(restored.automatic(MEMBER,123));
    restored.forget(MEMBER);
    assertNull(restored.read());
    assertTrue(root.joinSegment("member.txt").exists());
  }

  @Test public void destinationAndHeadersArePinned() throws Exception {
    assertTrue(LogPanel.hostedBeta());
    AtomicInteger calls = new AtomicInteger();
    OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain -> {
      calls.incrementAndGet();
      okhttp3.Request r = chain.request();
      assertEquals(Website.ORIGIN + "/v1/state", r.url().toString());
      assertEquals("https",r.url().scheme());
      assertEquals("Bearer " + MEMBER,r.header("Authorization"));
      assertEquals("no-store",r.header("Cache-Control"));
      Buffer body = new Buffer();
      r.body().writeTo(body);
      assertEquals("{}", body.readUtf8());
      return new Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(302)
          .header("Location","https://example.invalid/").message("Redirect")
          .body(ResponseBody.create(null,"")).build();
    }).build();
    try {
      new Website(http,new Gson(),MEMBER).sync(null);
      fail("Redirect accepted");
    } catch (java.io.IOException expected) {
      assertEquals(1,calls.get());
    }
  }
}
