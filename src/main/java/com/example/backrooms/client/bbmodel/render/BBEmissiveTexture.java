package com.example.backrooms.client.bbmodel.render;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

record BBEmissiveTexture(byte[] base, byte[] glow) {
    static BBEmissiveTexture split(byte[] png) throws IOException {
        BufferedImage source = readPng(png);
        int width = source.getWidth();
        int height = source.getHeight();
        var base = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var glow = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var row = new int[width];
        for (int y = 0; y < height; y++) {
            source.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x++) {
                int alpha = row[x] >>> 24;
                int rgb = row[x] & 0x00FFFFFF;
                int baseAlpha = baseAlpha(alpha);
                base.setRGB(x, y, (baseAlpha << 24) | rgb);
                glow.setRGB(x, y, ((baseAlpha == 0 ? 0 : 255 - alpha) << 24) | rgb);
            }
        }
        return new BBEmissiveTexture(writePng(base), writePng(glow));
    }

    static int baseAlpha(int sourceAlpha) {
        // Blockbench discards alpha below 0.01 before converting the base to opaque.
        return sourceAlpha < 3 ? 0 : 255;
    }

    private static BufferedImage readPng(byte[] png) throws IOException {
        var readers = ImageIO.getImageReadersByFormatName("png");
        if (!readers.hasNext()) throw new IOException("No PNG reader");
        var reader = readers.next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(png))) {
            reader.setInput(input, true, true);
            return reader.read(0);
        } finally {
            reader.dispose();
        }
    }

    private static byte[] writePng(BufferedImage image) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            if (!ImageIO.write(image, "png", output)) throw new IOException("No PNG writer");
        }
        return bytes.toByteArray();
    }
}
