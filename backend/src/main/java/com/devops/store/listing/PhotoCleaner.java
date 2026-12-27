package com.devops.store.listing;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Set;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import com.devops.store.common.BadRequestException;

/**
 * Turns an upload into a new JPEG. Only the visible picture survives, so the GPS position that phones store
 * in photos, and anything else hidden in the file, is never saved or shown.
 */
final class PhotoCleaner {

    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int MAX_SIDE = 1600;

    private static final long MAX_PIXELS = 25_000_000L;
    private static final int MAX_UPLOAD_SIDE = 10_000;
    private static final float QUALITY = 0.85f;
    private static final Set<String> FORMATS = Set.of("jpeg", "png");

    private PhotoCleaner() {}

    static byte[] clean(byte[] upload) {
        if (upload.length == 0 || upload.length > MAX_BYTES) {
            throw new BadRequestException("Photos must be at most 2 MB");
        }
        try {
            byte[] jpeg = toJpeg(decode(upload));
            if (jpeg.length > MAX_BYTES) {
                throw new BadRequestException("This photo is too detailed. Try a smaller one.");
            }
            return jpeg;
        } catch (BadRequestException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            // Damaged files make the decoder fail in many ways, and all of them are the sender's mistake.
            throw unreadable();
        }
    }

    private static BufferedImage decode(byte[] upload) throws IOException {
        try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(upload))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw unreadable();
            }
            ImageReader reader = readers.next();
            try {
                // Goes by the file's content. The name and type sent by the browser prove nothing.
                if (!FORMATS.contains(reader.getFormatName().toLowerCase())) {
                    throw unreadable();
                }
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                // Checked before decoding, because a tiny file can unpack into gigabytes. The side limit matters
                // too: a picture 25 million pixels wide and 1 high needs huge row buffers.
                if (Math.max(width, height) > MAX_UPLOAD_SIDE || (long) width * height > MAX_PIXELS) {
                    throw new BadRequestException("This photo has too many pixels. Try a smaller one.");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                int step = Math.max(1, Math.ceilDiv(Math.max(width, height), MAX_SIDE));
                param.setSourceSubsampling(step, step, 0, 0);
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        }
    }

    private static byte[] toJpeg(BufferedImage source) throws IOException {
        BufferedImage flat = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = flat.createGraphics();
        try {
            // JPEG has no transparency.
            graphics.drawImage(source, 0, 0, Color.WHITE, null);
        } finally {
            graphics.dispose();
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream output = new MemoryCacheImageOutputStream(bytes)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(QUALITY);
            writer.setOutput(output);
            writer.write(null, new IIOImage(flat, null, null), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    private static BadRequestException unreadable() {
        return new BadRequestException("This file could not be read as a JPEG or PNG photo");
    }
}
