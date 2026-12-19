package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.image.constants.ImageType;
import com.devterse.terselog.api.image.exception.ImageException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 업로드 이미지를 디코드한 뒤 같은 형식으로 다시 인코딩한다. 원본의 메타데이터(EXIF GPS·기기 정보, PNG 텍스트 청크 등)와
 * 이미지 데이터 뒤에 덧붙인 내용(폴리글랏)은 새 파일에 들어가지 않는다.
 * 디코드 전에 헤더의 가로·세로로 픽셀 수를 확인해 압축 폭탄(작은 파일, 거대한 해상도)을 막는다.
 * JPEG는 EXIF가 사라지면 회전 정보도 사라지므로 Orientation을 픽셀에 반영한 뒤 저장한다.
 * <p>
 * 디코드한 이미지는 픽셀당 최대 4바이트(RGBA)를 힙에 올리므로, 픽셀 상한 안의 이미지도 동시에 많이 들어오면 OOM이 날 수 있다.
 * 그래서 원본 읽기부터 디코드·인코딩까지를 동시에 {@code app.image.max-concurrent-decodes}개까지만 실행하고,
 * {@code app.image.decode-wait-timeout} 안에 차례가 오지 않으면 503(i017)으로 거부한다.
 * 회원별 한도(429)와 달리 서버 전체의 일시적 처리 용량 부족이라 503을 쓴다.
 * 원본도 차례를 얻은 뒤에 읽으므로, 기다리는 요청의 원본(최대 multipart 한도)은 힙에 올라가지 않는다.
 */
@Slf4j
@Component
public class ImageSanitizer {

    public static final String MAX_PIXELS_KEY = "app.image.max-pixels";
    public static final String MAX_CONCURRENT_DECODES_KEY = "app.image.max-concurrent-decodes";
    public static final String DECODE_WAIT_TIMEOUT_KEY = "app.image.decode-wait-timeout";
    static final float JPEG_QUALITY = 0.9f;

    private static final int MARKER_APP1 = 0xE1;
    private static final int MARKER_SOS = 0xDA;
    private static final int MARKER_EOI = 0xD9;
    private static final byte[] EXIF_HEADER = "Exif\0\0".getBytes(StandardCharsets.US_ASCII);
    private static final int TIFF_HEADER_LENGTH = 8;
    private static final int IFD_ENTRY_LENGTH = 12;
    private static final int TAG_ORIENTATION = 0x0112;
    private static final int ORIENTATION_NORMAL = 1;
    private static final int ORIENTATION_MAX = 8;

    private final long maxPixels;
    private final Semaphore decodePermits;
    private final Duration decodeWaitTimeout;

    public ImageSanitizer(@Value("${" + MAX_PIXELS_KEY + "}") long maxPixels,
                          @Value("${" + MAX_CONCURRENT_DECODES_KEY + "}") int maxConcurrentDecodes,
                          @Value("${" + DECODE_WAIT_TIMEOUT_KEY + "}") Duration decodeWaitTimeout) {
        this.maxPixels = maxPixels;
        this.decodePermits = new Semaphore(maxConcurrentDecodes, true);
        this.decodeWaitTimeout = decodeWaitTimeout;
    }

    /**
     * 원본을 읽어 검사·디코드하고 메타데이터 없이 다시 인코딩한 바이트를 돌려준다.
     * 원본은 차례(permit)를 얻은 뒤에 읽는다. 형식({@code type})은 호출하는 쪽이 앞부분 매직 바이트로 판별해 넘긴다.
     */
    public byte[] sanitize(InputStreamSource source, ImageType type) {
        acquireDecodePermit();
        try {
            byte[] original = readAll(source);
            BufferedImage image = decode(original, type);
            if (type == ImageType.JPEG) {
                image = applyOrientation(image, readJpegOrientation(original));
            }
            return encode(image, type);
        } finally {
            decodePermits.release();
        }
    }

    private void acquireDecodePermit() {
        try {
            if (!decodePermits.tryAcquire(decodeWaitTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("이미지 동시 디코드 한도 초과로 거부");
                throw ImageException.processingBusy();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ImageException.processingBusy();
        }
    }

    private byte[] readAll(InputStreamSource source) {
        try (InputStream in = source.getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            log.error("업로드 파일 읽기 실패", e);
            throw ImageException.uploadFailed();
        }
    }

    private BufferedImage decode(byte[] original, ImageType type) {
        ImageReader reader = ImageIO.getImageReadersByFormatName(type.getFormatName()).next();
        // 임시 파일 캐시를 쓰지 않도록 메모리 스트림을 직접 만든다(원본은 multipart 한도 안의 크기)
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(original))) {
            reader.setInput(in, true, true);   // 메타데이터는 읽지 않는다
            long width = reader.getWidth(0);
            long height = reader.getHeight(0);
            if (width <= 0 || height <= 0) {
                throw ImageException.invalid();
            }
            if (width * height > maxPixels) {
                throw ImageException.tooManyPixels();
            }
            return reader.read(0);
        } catch (IOException | RuntimeException e) {
            if (e instanceof ImageException imageException) {
                throw imageException;
            }
            log.warn("이미지 디코드 실패 type={} cause={}", type, e.getClass().getName());
            throw ImageException.invalid();
        } finally {
            reader.dispose();
        }
    }

    private byte[] encode(BufferedImage image, ImageType type) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName(type.getFormatName()).next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (type == ImageType.JPEG) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
            }
            writer.write(null, new IIOImage(image, null, null), param);   // 메타데이터 없이 쓴다
        } catch (IOException | RuntimeException e) {
            log.warn("이미지 인코딩 실패 type={} cause={}", type, e.getClass().getName());
            throw ImageException.invalid();
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    /** EXIF Orientation(1~8)에 맞게 픽셀을 돌리거나 뒤집는다 */
    static BufferedImage applyOrientation(BufferedImage src, int orientation) {
        if (orientation <= ORIENTATION_NORMAL || orientation > ORIENTATION_MAX) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation >= 5;
        // new AffineTransform(m00, m10, m01, m11, m02, m12): x' = m00*x + m01*y + m02, y' = m10*x + m11*y + m12
        AffineTransform t = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);     // 좌우 반전
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);    // 180도
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);     // 상하 반전
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);      // transpose
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);     // 시계 방향 90도
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);    // transverse
            default -> new AffineTransform(0, -1, 1, 0, 0, w);    // 8: 반시계 방향 90도
        };
        int imageType = src.getType() == BufferedImage.TYPE_CUSTOM ? BufferedImage.TYPE_INT_RGB : src.getType();
        BufferedImage dst = new BufferedImage(swap ? h : w, swap ? w : h, imageType);
        Graphics2D g = dst.createGraphics();
        try {
            g.drawImage(src, t, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    /** JPEG의 APP1(Exif) 세그먼트에서 IFD0의 Orientation 값을 읽는다. 없거나 형식이 맞지 않으면 1(회전 없음) */
    static int readJpegOrientation(byte[] d) {
        int i = 2;   // SOI 다음
        while (i + 4 <= d.length && (d[i] & 0xFF) == 0xFF) {
            int marker = d[i + 1] & 0xFF;
            if (marker == MARKER_SOS || marker == MARKER_EOI) {
                break;
            }
            int length = u16(d, i + 2, false);
            int start = i + 4;
            int end = i + 2 + length;
            if (length < 2 || end > d.length) {
                break;
            }
            if (marker == MARKER_APP1 && end - start >= EXIF_HEADER.length + TIFF_HEADER_LENGTH
                    && Arrays.equals(d, start, start + EXIF_HEADER.length, EXIF_HEADER, 0, EXIF_HEADER.length)) {
                return readTiffOrientation(d, start + EXIF_HEADER.length, end);
            }
            i = end;
        }
        return ORIENTATION_NORMAL;
    }

    private static int readTiffOrientation(byte[] d, int tiff, int end) {
        boolean little;
        if (d[tiff] == 'I' && d[tiff + 1] == 'I') {
            little = true;
        } else if (d[tiff] == 'M' && d[tiff + 1] == 'M') {
            little = false;
        } else {
            return ORIENTATION_NORMAL;
        }
        long ifdOffset = u32(d, tiff + 4, little);
        if (ifdOffset < TIFF_HEADER_LENGTH || tiff + ifdOffset + 2 > end) {
            return ORIENTATION_NORMAL;
        }
        int ifd = (int) (tiff + ifdOffset);
        int count = u16(d, ifd, little);
        for (int k = 0; k < count; k++) {
            int entry = ifd + 2 + k * IFD_ENTRY_LENGTH;
            if (entry + IFD_ENTRY_LENGTH > end) {
                break;
            }
            if (u16(d, entry, little) == TAG_ORIENTATION) {
                int value = u16(d, entry + 8, little);   // SHORT 1개는 값 필드 앞 2바이트에 들어 있다
                return value >= ORIENTATION_NORMAL && value <= ORIENTATION_MAX ? value : ORIENTATION_NORMAL;
            }
        }
        return ORIENTATION_NORMAL;
    }

    private static int u16(byte[] d, int i, boolean little) {
        int a = d[i] & 0xFF;
        int b = d[i + 1] & 0xFF;
        return little ? (b << 8) | a : (a << 8) | b;
    }

    private static long u32(byte[] d, int i, boolean little) {
        long hi = u16(d, little ? i + 2 : i, little);
        long lo = u16(d, little ? i : i + 2, little);
        return (hi << 16) | lo;
    }
}
