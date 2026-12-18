package dk.bjarkemt.grouplog;

import static org.junit.Assert.*;
import org.junit.Test;

public class CreditsTest {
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

}
