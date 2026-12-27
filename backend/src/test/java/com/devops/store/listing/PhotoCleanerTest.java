package com.devops.store.listing;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

import com.devops.store.common.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhotoCleanerTest {

    @Test
    void savesANewJpegWithoutHiddenDetails() throws IOException {
        byte[] jpeg = image(60, 40, "jpg");
        byte[] secret = "Exif\0\0GPS 6.9271N 79.8612E".getBytes(StandardCharsets.ISO_8859_1);
        // Adds an EXIF block straight after the two-byte JPEG header, where phones put it, and a hidden tail.
        ByteBuffer withSecrets = ByteBuffer.allocate(jpeg.length + secret.length + 4 + secret.length);
        withSecrets.put(jpeg, 0, 2).put((byte) 0xFF).put((byte) 0xE1).putShort((short) (secret.length + 2)).put(secret)
                .put(jpeg, 2, jpeg.length - 2).put(secret);

        byte[] cleaned = PhotoCleaner.clean(withSecrets.array());

        assertThat(new String(withSecrets.array(), StandardCharsets.ISO_8859_1)).contains("GPS");
        assertThat(new String(cleaned, StandardCharsets.ISO_8859_1)).doesNotContain("GPS", "Exif");
        BufferedImage result = read(cleaned);
        assertThat(result.getWidth()).isEqualTo(60);
        assertThat(result.getHeight()).isEqualTo(40);
    }

    @Test
    void shrinksLargePhotosAndMakesClearAreasWhite() throws IOException {
        BufferedImage large = read(PhotoCleaner.clean(image(3300, 1000, "png")));

        assertThat(large.getWidth()).isEqualTo(1100);
        assertThat(new Color(large.getRGB(large.getWidth() - 1, large.getHeight() - 1)).getRed()).isGreaterThan(250);
    }

    @Test
    void rejectsEverythingThatIsNotAReadableJpegOrPng() throws IOException {
        byte[] damaged = Arrays.copyOf(image(400, 400, "png"), 60);
        for (byte[] bad : new byte[][] {
                new byte[0],
                new byte[PhotoCleaner.MAX_BYTES + 1],
                "<svg onload=alert(1)></svg>".getBytes(StandardCharsets.UTF_8),
                image(10, 10, "gif"),
                damaged
        }) {
            assertThatThrownBy(() -> PhotoCleaner.clean(bad)).isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void refusesASmallFileThatClaimsAnEnormousPicture() throws IOException {
        for (int[] size : new int[][] {{9_000, 9_000}, {25_000_000, 1}, {1, 25_000_000}}) {
            byte[] png = image(10, 10, "png");
            ByteBuffer header = ByteBuffer.wrap(png);
            header.putInt(16, size[0]).putInt(20, size[1]);
            CRC32 checksum = new CRC32();
            checksum.update(png, 12, 17);
            header.putInt(29, (int) checksum.getValue());

            assertThatThrownBy(() -> PhotoCleaner.clean(png))
                    .isInstanceOf(BadRequestException.class).hasMessageContaining("too many pixels");
        }
    }

    /** Red on the left half. The right half is clear when the format allows it. */
    private byte[] image(int width, int height, String format) throws IOException {
        int type = "png".equals(format) ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage image = new BufferedImage(width, height, type);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, width / 2, height);
        graphics.dispose();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, bytes)).isTrue();
        return bytes.toByteArray();
    }

    private BufferedImage read(byte[] bytes) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }
}
