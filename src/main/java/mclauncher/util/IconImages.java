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

    /**
     * El icono como logo, dentro de maxW×maxH. Si es un dibujo con márgenes transparentes (p. ej. un título horizontal
     * guardado en un icono cuadrado) se quitan, para que ocupe el hueco; si no, se dibuja como siempre, cuadrado.
     */
    public static BufferedImage logo(String id, String name, Path iconFile, int maxW, int maxH) {
        BufferedImage src = null;
        if (iconFile != null && Files.isRegularFile(iconFile)) {
            try {
                src = ImageIO.read(iconFile.toFile());
            } catch (IOException ignored) {
                // se usa el generado
            }
        }
        BufferedImage cut = src == null ? null : trim(src);
        if (cut == null) return render(id, name, iconFile, Math.min(maxW, maxH));
        double k = Math.min((double) maxW / cut.getWidth(), (double) maxH / cut.getHeight());
        int w = Math.max(1, (int) Math.round(cut.getWidth() * k)), h = Math.max(1, (int) Math.round(cut.getHeight() * k));
        while (cut.getWidth() / 2 >= w && cut.getHeight() / 2 >= h) cut = resize(cut, cut.getWidth() / 2, cut.getHeight() / 2);
        return resize(cut, w, h);
    }

    /** Los colores del icono promediados en cols×rows puntos opacos (para el fondo generado de su página). */
    public static BufferedImage tones(String id, String name, Path iconFile, int cols, int rows) {
        BufferedImage src = logo(id, name, iconFile, 128, 128), out = new BufferedImage(cols, rows, BufferedImage.TYPE_INT_RGB);
        for (int cy = 0; cy < rows; cy++) {
            for (int cx = 0; cx < cols; cx++) {
                long r = 0, g = 0, b = 0, a = 0;
                for (int y = cy * src.getHeight() / rows; y < (cy + 1) * src.getHeight() / rows; y++) {
                    for (int x = cx * src.getWidth() / cols; x < (cx + 1) * src.getWidth() / cols; x++) {
                        int p = src.getRGB(x, y), al = p >>> 24;
                        a += al;
                        r += (p >> 16 & 255) * al;
                        g += (p >> 8 & 255) * al;
                        b += (p & 255) * al;
                    }
                }
                if (a > 0) out.setRGB(cx, cy, (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a));
            }
        }
        return out;
    }

    /** Sin los bordes transparentes; null si no los tiene (o si está vacía). */
    private static BufferedImage trim(BufferedImage img) {
        if (!img.getColorModel().hasAlpha()) return null;
        int x0 = img.getWidth(), y0 = img.getHeight(), x1 = -1, y1 = -1;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (img.getRGB(x, y) >>> 24 < 16) continue;
                x0 = Math.min(x0, x);
                x1 = Math.max(x1, x);
                y0 = Math.min(y0, y);
                y1 = y;
            }
        }
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        return x1 < 0 || w == img.getWidth() && h == img.getHeight() ? null : img.getSubimage(x0, y0, w, h);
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

    private static BufferedImage resize(BufferedImage src, int size) { return resize(src, size, size); }

    private static BufferedImage resize(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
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
