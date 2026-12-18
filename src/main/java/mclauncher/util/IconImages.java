package mclauncher.util;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/** Iconos de instancia: la imagen subida o uno generado con las iniciales. */
public final class IconImages {
    private IconImages() {}

    /** Imagen cuadrada de size×size con esquinas redondeadas. */
    public static BufferedImage render(String id, String name, Path iconFile, int size) {
        BufferedImage src = null;
        if (iconFile != null && Files.isRegularFile(iconFile)) {
            try {
                src = ImageIO.read(iconFile.toFile());
            } catch (IOException ignored) {
                // se usa el generado
            }
        }
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        float arc = size * 0.22f;
        RoundRectangle2D shape = new RoundRectangle2D.Float(0, 0, size, size, arc, arc);

        if (src != null) {
            // Máscara redondeada y la imagen recortada al centro.
            g.setColor(Color.WHITE);
            g.fill(shape);
            g.setComposite(AlphaComposite.SrcIn);
            int s = Math.min(src.getWidth(), src.getHeight());
            int x = (src.getWidth() - s) / 2, y = (src.getHeight() - s) / 2;
            BufferedImage scaled = scale(src.getSubimage(x, y, s, s), size);
            g.drawImage(scaled, 0, 0, null);
        } else {
            float hue = ((id == null ? 0 : id.hashCode()) & 0xffff) / (float) 0xffff;
            Color top = Color.getHSBColor(hue, 0.55f, 0.78f);
            Color bottom = Color.getHSBColor(hue, 0.65f, 0.48f);
            g.setPaint(new GradientPaint(0, 0, top, 0, size, bottom));
            g.fill(shape);
            String initials = initials(name);
            g.setColor(new Color(255, 255, 255, 235));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.round(size * (initials.length() > 1 ? 0.38f : 0.48f))));
            FontMetrics fm = g.getFontMetrics();
            g.drawString(initials, (size - fm.stringWidth(initials)) / 2f, (size - fm.getHeight()) / 2f + fm.getAscent());
        }
        g.dispose();
        return out;
    }

    /** Escalado progresivo para que las imágenes grandes no se vean pixeladas. */
    public static BufferedImage scale(BufferedImage src, int size) {
        BufferedImage cur = src;
        int w = src.getWidth();
        while (w / 2 >= size) {
            w /= 2;
            cur = resize(cur, w);
        }
        return w == size ? cur : resize(cur, size);
    }

    private static BufferedImage resize(BufferedImage src, int size) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, size, size, null);
        g.dispose();
        return out;
    }

    /** "data:image/png;base64,..." — formato que acepta el launcher oficial para iconos de perfil. */
    public static String dataUri(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    static String initials(String name) {
        if (name == null || name.isBlank()) return "?";
        String[] words = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            int cp = w.codePointAt(0);
            if (Character.isLetterOrDigit(cp)) sb.appendCodePoint(Character.toUpperCase(cp));
            if (sb.length() >= 2) break;
        }
        return sb.isEmpty() ? "?" : sb.toString();
    }
}
