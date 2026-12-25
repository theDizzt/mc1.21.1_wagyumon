import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

// Run from project root with java scripts/HealthDigits.java
class HealthDigits {
    public static void main(String[] args) throws Exception {
        var assets = "src/client/resources/assets/wagyumon/";
        var font = Font.createFont(Font.TRUETYPE_FONT, new File(assets+"font/kleague_basic.ttf")).deriveFont(100f);
        var image = new BufferedImage(12*64, 48*64, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        var digits = font.createGlyphVector(g.getFontRenderContext(), "0123456789");
        var bounds = digits.getVisualBounds();
        var widths = new java.util.StringJoiner(", ");
        for (int i=0; i<12; i++) {
            var glyph = font.createGlyphVector(g.getFontRenderContext(), "0123456789/%".substring(i,i+1)).getOutline();
            var b = glyph.getBounds2D();
            if (b.isEmpty()) throw new IllegalStateException();
            var line = i < 10 ? bounds : b;
            // Keep the percent sign inside the square sampled by the HUD.
            double ratio = i == 11 ? .9 : b.getWidth() / line.getHeight();
            widths.add(Float.toString((float)ratio) + "f");
            for (int h=1; h<=48; h++) {
                double width = ratio * h;
                var t = AffineTransform.getTranslateInstance(i*64+8+width/2, (h-1)*64+8);
                t.scale(width/b.getWidth(), h/line.getHeight());
                t.translate(-b.getCenterX(), -line.getY());
                var shape = t.createTransformedShape(glyph);
                g.setStroke(new BasicStroke(Math.max(1.5f,h*.15f),BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                g.setColor(Color.BLACK);
                g.draw(shape);
                g.setColor(Color.WHITE);
                g.fill(shape);
            }
        }
        g.dispose();
        System.out.println(widths);
        ImageIO.write(image,"png",new File(assets+"textures/health_digits.png"));
    }
}
