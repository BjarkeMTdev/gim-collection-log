package dk.bjarkemt.grouplog;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.ImageIcon;

/** Only loads assets inside this plugin. The stable boss ID survives display-name edits. */
final class BossPortrait {
  static Icon load(String id) {
    String slug = id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    BufferedImage canvas = new BufferedImage(29, 29, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = canvas.createGraphics();
    try (InputStream stream = BossPortrait.class.getResourceAsStream("/bosses/" + slug + ".png")) {
      BufferedImage source = stream == null ? null : ImageIO.read(stream);
      if (source != null) {
        double scale = Math.min(1.0, 29.0 / Math.max(source.getWidth(), source.getHeight()));
        int w = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(source.getHeight() * scale));
        g.setRenderingHint(
            RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(source, (29 - w) / 2, (29 - h) / 2, w, h, null);
      } else {
        g.setColor(LogPanel.SOFT);
        g.fillRoundRect(2, 2, 25, 25, 7, 7);
        g.setColor(LogPanel.GOLD);
        g.drawString("?", 11, 19);
      }
    } catch (IOException ignored) {
      // A damaged optional icon should not block group sync.
    } finally {
      g.dispose();
    }
    return new ImageIcon(canvas);
  }
}
