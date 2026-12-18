import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Convierte el logo PNG en un .ico de Windows con varios tamaños (para el .exe).
 * Uso: java tools/MakeIco.java src/main/resources/mclauncher/logo.png build/packaging/logo.ico
 */
public class MakeIco {
    private static final int[] SIZES = {16, 20, 24, 32, 40, 48, 64, 128, 256};

    public static void main(String[] args) throws Exception {
        BufferedImage src = ImageIO.read(new File(args[0]));
        List<byte[]> images = new ArrayList<>();
        for (int s : SIZES) {
            BufferedImage img = scale(src, s);
            // 256 en PNG (lo normal en .ico modernos); el resto en mapa de bits, que entiende cualquier programa.
            images.add(s >= 256 ? png(img) : bmp(img));
        }
        int offset = 6 + 16 * SIZES.length;
        ByteBuffer head = ByteBuffer.allocate(offset).order(ByteOrder.LITTLE_ENDIAN);
        head.putShort((short) 0).putShort((short) 1).putShort((short) SIZES.length);
        for (int i = 0; i < SIZES.length; i++) {
            int s = SIZES[i];
            head.put((byte) (s >= 256 ? 0 : s)).put((byte) (s >= 256 ? 0 : s)).put((byte) 0).put((byte) 0);
            head.putShort((short) 1).putShort((short) 32);
            head.putInt(images.get(i).length).putInt(offset);
            offset += images.get(i).length;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(head.array());
        for (byte[] b : images) out.write(b);
        File dest = new File(args[1]);
        if (dest.getParentFile() != null) dest.getParentFile().mkdirs();
        Files.write(dest.toPath(), out.toByteArray());
        System.out.println("Icono creado: " + dest + " (" + out.size() / 1024 + " KB)");
    }

    /** Reduce por pasos (a la mitad cada vez) para que los tamaños pequeños no salgan dentados. */
    private static BufferedImage scale(BufferedImage src, int size) {
        BufferedImage img = src;
        int w = src.getWidth();
        while (w / 2 >= size) {
            w /= 2;
            img = resize(img, w);
        }
        return w == size ? img : resize(img, size);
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

    private static byte[] png(BufferedImage img) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ImageIO.write(img, "png", b);
        return b.toByteArray();
    }

    /** Mapa de bits de 32 bits (BGRA, de abajo arriba) con su máscara de transparencia. */
    private static byte[] bmp(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int maskRow = ((w + 31) / 32) * 4;
        ByteBuffer b = ByteBuffer.allocate(40 + w * h * 4 + maskRow * h).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(40).putInt(w).putInt(h * 2).putShort((short) 1).putShort((short) 32)
                .putInt(0).putInt(w * h * 4 + maskRow * h).putInt(0).putInt(0).putInt(0).putInt(0);
        for (int y = h - 1; y >= 0; y--) {
            for (int x = 0; x < w; x++) {
                int p = img.getRGB(x, y);
                b.put((byte) p).put((byte) (p >> 8)).put((byte) (p >> 16)).put((byte) (p >>> 24));
            }
        }
        for (int y = h - 1; y >= 0; y--) {
            byte[] row = new byte[maskRow];
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x, y) >>> 24) == 0) row[x / 8] |= (byte) (0x80 >> (x % 8));
            }
            b.put(row);
        }
        return b.array();
    }
}
