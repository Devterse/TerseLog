package com.devterse.terselog.api.image.service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

/** 이미지 테스트용 실제 JPEG·PNG 바이트를 만든다(EXIF·텍스트 청크·덧붙은 데이터 주입 포함). */
final class ImageTestFixtures {

    static final String EXIF_SECRET = "GPS-LAT-37.5665-SECRET";
    static final String COMMENT_SECRET = "JPEG-COMMENT-SECRET";
    static final String PNG_TEXT_SECRET = "PNG-TEXT-SECRET";
    static final String TRAILING_SECRET = "TRAILING-POLYGLOT-PAYLOAD";

    private ImageTestFixtures() {
    }

    static BufferedImage rgb(int width, int height, int color) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, color);
            }
        }
        return image;
    }

    static byte[] write(BufferedImage image, String format) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(image, format, out)) {
                throw new IllegalStateException("writer 없음: " + format);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static byte[] png(int width, int height) {
        return write(rgb(width, height, 0x3366CC), "png");
    }

    static byte[] jpeg(int width, int height) {
        return write(rgb(width, height, 0x3366CC), "jpeg");
    }

    // ---------------------------------------------------------------- JPEG

    /** SOI와 JFIF(APP0) 뒤에 세그먼트를 끼워 넣는다 */
    static byte[] insertAfterApp0(byte[] jpeg, byte[] segment) {
        int at = 2;
        if ((jpeg[2] & 0xFF) == 0xFF && (jpeg[3] & 0xFF) == 0xE0) {
            at = 4 + (((jpeg[4] & 0xFF) << 8) | (jpeg[5] & 0xFF));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, at);
        out.write(segment, 0, segment.length);
        out.write(jpeg, at, jpeg.length - at);
        return out.toByteArray();
    }

    static byte[] segment(int marker, byte[] payload) {
        ByteBuffer b = ByteBuffer.allocate(4 + payload.length);
        b.put((byte) 0xFF).put((byte) marker).putShort((short) (payload.length + 2)).put(payload);
        return b.array();
    }

    /** Orientation 하나(IFD0 항목 1개)와 임의 ASCII 문자열(GPS 흉내)을 담은 Exif APP1 세그먼트 */
    static byte[] exifSegment(int orientation, boolean littleEndian, String secret) {
        ByteBuffer b = ByteBuffer.allocate(256).order(littleEndian ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        b.put("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        b.put(littleEndian ? (byte) 'I' : (byte) 'M').put(littleEndian ? (byte) 'I' : (byte) 'M');
        b.putShort((short) 42);
        b.putInt(8);                        // IFD0 오프셋
        b.putShort((short) 1);              // 항목 수
        b.putShort((short) 0x0112);         // Orientation
        b.putShort((short) 3);              // SHORT
        b.putInt(1);                        // 개수
        b.putShort((short) orientation);    // 값(앞 2바이트)
        b.putShort((short) 0);
        b.putInt(0);                        // 다음 IFD 없음
        b.put(secret.getBytes(StandardCharsets.US_ASCII));
        byte[] payload = new byte[b.position()];
        b.flip();
        b.get(payload);
        return segment(0xE1, payload);
    }

    static byte[] jpegWithExif(BufferedImage image, int orientation, boolean littleEndian) {
        byte[] base = write(image, "jpeg");
        byte[] withExif = insertAfterApp0(base, exifSegment(orientation, littleEndian, EXIF_SECRET));
        return insertAfterApp0(withExif, segment(0xFE, COMMENT_SECRET.getBytes(StandardCharsets.US_ASCII)));
    }

    static byte[] append(byte[] data, String tail) {
        byte[] t = tail.getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[data.length + t.length];
        System.arraycopy(data, 0, out, 0, data.length);
        System.arraycopy(t, 0, out, data.length, t.length);
        return out;
    }

    // ---------------------------------------------------------------- PNG

    private static final int PNG_SIGNATURE_LENGTH = 8;
    private static final int PNG_IHDR_END = PNG_SIGNATURE_LENGTH + 4 + 4 + 13 + 4;

    static byte[] pngChunk(String type, byte[] data) {
        ByteBuffer b = ByteBuffer.allocate(12 + data.length);
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        b.putInt(data.length).put(typeBytes).put(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        b.putInt((int) crc.getValue());
        return b.array();
    }

    /** IHDR 바로 뒤에 tEXt 청크를 넣고, IEND 뒤에 임의 데이터를 덧붙인다 */
    static byte[] pngWithTextAndTrailer(byte[] png) {
        byte[] text = pngChunk("tEXt", ("Comment\0" + PNG_TEXT_SECRET).getBytes(StandardCharsets.ISO_8859_1));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(png, 0, PNG_IHDR_END);
        out.write(text, 0, text.length);
        out.write(png, PNG_IHDR_END, png.length - PNG_IHDR_END);
        return append(out.toByteArray(), TRAILING_SECRET);
    }

    /** IHDR의 가로·세로를 바꾸고 CRC를 다시 계산한다(실제 픽셀 데이터는 그대로라 디코드하면 실패한다) */
    static byte[] pngWithHeaderSize(byte[] png, int width, int height) {
        byte[] copy = png.clone();
        ByteBuffer b = ByteBuffer.wrap(copy);
        b.putInt(PNG_SIGNATURE_LENGTH + 8, width);
        b.putInt(PNG_SIGNATURE_LENGTH + 12, height);
        CRC32 crc = new CRC32();
        crc.update(copy, PNG_SIGNATURE_LENGTH + 4, 4 + 13);
        b.putInt(PNG_SIGNATURE_LENGTH + 8 + 13, (int) crc.getValue());
        return copy;
    }

    static boolean contains(byte[] data, String text) {
        return new String(data, StandardCharsets.ISO_8859_1).contains(new String(text.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.ISO_8859_1));
    }
}
