package dk.bjarkemt.grouplog;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Local notices remain accessible without a group or a network request. */
final class Credits {
  private Credits() {}

  static void show(Component parent) {
    JOptionPane.showMessageDialog(
        parent, content(), "GIM Collection Log · Credits & licences", JOptionPane.PLAIN_MESSAGE);
  }

  static JPanel content() {
    JPanel panel = new JPanel(new BorderLayout(0, 10));
    JTabbedPane tabs = new JTabbedPane();
    tabs.addTab("Credits", page("/gim-credits.txt"));
    tabs.addTab("Licences", page("/gim-licences.txt"));
    tabs.addTab("Image sources", page("/ARTWORK.md"));
    tabs.setPreferredSize(new Dimension(415, 305));
    panel.add(tabs);
    JPanel contact = new JPanel(new BorderLayout(8, 0));
    contact.add(new JLabel("Licensing enquiries"), BorderLayout.WEST);
    JTextField address = new JTextField("dev@bjarkemt.dk");
    address.setEditable(false);
    address.setForeground(LogPanel.MINT);
    address.setBackground(LogPanel.BG);
    address.getAccessibleContext().setAccessibleName("Licensing email address");
    address.setToolTipText("Select the email address to copy it");
    contact.add(address);
    panel.add(contact, BorderLayout.SOUTH);
    return panel;
  }

  private static JScrollPane page(String resource) {
    JTextArea text = new JTextArea();
    text.setEditable(false);
    text.setLineWrap(true);
    text.setWrapStyleWord(true);
    text.setBackground(LogPanel.BG);
    text.setForeground(LogPanel.WHITE);
    text.setBorder(new EmptyBorder(10, 12, 10, 12));
    try (InputStream stream = Credits.class.getResourceAsStream(resource)) {
      if (stream == null) throw new IOException("Missing notice");
      text.setText(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      text.setText("Could not load this notice. See Credits & licences on the group website.");
    }
    text.setCaretPosition(0);
    return new JScrollPane(text);
  }
}
