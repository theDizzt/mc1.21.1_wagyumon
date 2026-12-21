import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

// Run from project root with java scripts/HealthDigits.java
class HealthDigits {
    public static void main(String[] args) throws Exception {
        var assets = "src/client/resources/assets/wagyumon/";
        var font = Font.createFont(Font.TRUETYPE_FONT, new File(assets+"font/wagyumon_sans_bold.ttf")).deriveFont(100f);
        var image = new BufferedImage(12*64, 48*64, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        var digits = font.createGlyphVector(g.getFontRenderContext(), "0123456789");
        var bounds = digits.getVisualBounds();
        double widest = 0;
        for (int i=0; i<10; i++)
            widest = Math.max(widest, digits.getGlyphVisualBounds(i).getBounds2D().getWidth());
        for (int i=0; i<12; i++) {
            var glyph = font.createGlyphVector(g.getFontRenderContext(), "0123456789/%".substring(i,i+1)).getOutline();
            var b = glyph.getBounds2D();
            if (b.isEmpty()) throw new IllegalStateException();
            for (int h=1; h<=48; h++) {
                // Use one scale for all digits, retaining the narrow stem of 1.
                var line = i < 10 ? bounds : b;
                double width = (i == 11 ? .9 : i == 10 ? .44 : i == 1 ? .38 : .64) * h;
                var t = AffineTransform.getTranslateInstance(i*64+8+width/2, (h-1)*64+8);
                t.scale(width/(i < 10 && i != 1 ? widest : b.getWidth()), h/line.getHeight());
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
        ImageIO.write(image,"png",new File(assets+"textures/health_digits.png"));
    }
}
