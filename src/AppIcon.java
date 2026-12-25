import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;

final class AppIcon {
    private static final int[] SIZES = {16, 24, 32, 48, 64, 128, 256};

    private AppIcon() {}

    /** Writes the Windows icon file used when packaging the application. */
    public static void main(String[] args) throws IOException {
        List<byte[]> images = new ArrayList<>();
        for (int size : SIZES) {
            var png = new ByteArrayOutputStream();
            ImageIO.write(draw(size), "png", png);
            images.add(png.toByteArray());
        }
        int offset = 6 + 16 * SIZES.length;
        var file = ByteBuffer.allocate(offset + images.stream().mapToInt(image -> image.length).sum())
                .order(ByteOrder.LITTLE_ENDIAN);
        file.putShort((short) 0).putShort((short) 1).putShort((short) SIZES.length);
        for (int index = 0; index < SIZES.length; index++) {
            // A size of 256 is stored as zero in the one-byte fields.
            byte size = (byte) SIZES[index];
            int length = images.get(index).length;
            file.put(size).put(size).put((byte) 0).put((byte) 0).putShort((short) 1).putShort((short) 32)
                    .putInt(length).putInt(offset);
            offset += length;
        }
        images.forEach(file::put);
        Files.write(Path.of(args[0]), file.array());
    }

    static List<Image> images() {
        return IntStream.of(SIZES).<Image>mapToObj(AppIcon::draw).toList();
    }

    private static BufferedImage draw(int size) {
        var image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D icon = image.createGraphics();
        try {
            icon.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            icon.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            icon.scale(size / 32.0, size / 32.0);
            Color blue = new Color(0x244CC4);
            icon.setColor(blue);
            icon.fill(new RoundRectangle2D.Double(0, 0, 32, 32, 8, 8));
            icon.setColor(Color.WHITE);
            icon.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            icon.draw(new RoundRectangle2D.Double(11.5, 6.5, 9, 7, 3, 3));
            icon.fill(new RoundRectangle2D.Double(5, 10, 22, 16, 4, 4));
            icon.setColor(blue);
            icon.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            var check = new Path2D.Double();
            check.moveTo(11, 18);
            check.lineTo(14.5, 21.5);
            check.lineTo(21, 14.5);
            icon.draw(check);
        } finally {
            icon.dispose();
        }
        return image;
    }
}
