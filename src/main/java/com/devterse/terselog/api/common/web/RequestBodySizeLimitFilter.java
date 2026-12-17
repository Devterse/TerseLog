package com.devterse.terselog.api.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * JSON 등 요청 본문의 크기를 제한한다(아주 큰 본문을 끝까지 읽어 메모리를 쓰게 하는 요청 방지).
 *
 * <p>요청을 바로 거부하지 않고, 본문을 읽을 때 상한을 넘으면 {@link RequestBodyTooLargeException}을 던진다.
 * 그래서 응답은 컨트롤러 단계의 예외 처리(413 + 공통 응답 형식)를 거치고, Security 체인이 붙인 CORS 헤더도 유지된다.
 * Content-Length가 상한을 넘으면 첫 읽기에서 바로, 길이를 모르는 요청(chunked)은 읽은 양이 넘는 순간 던진다.
 * 본문을 읽지 않는 요청은 영향이 없다.
 *
 * <p>multipart(이미지 업로드)는 서블릿 컨테이너가 본문을 직접 읽으므로 이 필터가 아니라
 * {@code spring.servlet.multipart.max-request-size}가 제한한다.
 */
public class RequestBodySizeLimitFilter extends OncePerRequestFilter {

    private final long maxBytes;

    public RequestBodySizeLimitFilter(long maxBytes) {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("요청 본문 상한은 0보다 커야 합니다.");
        }
        this.maxBytes = maxBytes;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (isMultipart(request)) {
            chain.doFilter(request, response);
            return;
        }
        chain.doFilter(new LimitedRequest(request, maxBytes), response);
    }

    private static boolean isMultipart(HttpServletRequest request) {
        String contentType = request.getContentType();
        return contentType != null
                && StringUtils.startsWithIgnoreCase(contentType.strip(), MediaType.MULTIPART_FORM_DATA.getType() + "/");
    }

    private static final class LimitedRequest extends HttpServletRequestWrapper {

        private final long maxBytes;
        private ServletInputStream inputStream;
        private BufferedReader reader;

        private LimitedRequest(HttpServletRequest request, long maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (reader != null) {
                throw new IllegalStateException("getReader()가 이미 호출되었습니다.");
            }
            if (inputStream == null) {
                inputStream = new LimitedInputStream(super.getInputStream(), getContentLengthLong(), maxBytes);
            }
            return inputStream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            if (reader == null) {
                if (inputStream != null) {
                    throw new IllegalStateException("getInputStream()이 이미 호출되었습니다.");
                }
                String encoding = getCharacterEncoding();
                Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
                ServletInputStream limited = new LimitedInputStream(super.getInputStream(), getContentLengthLong(), maxBytes);
                reader = new BufferedReader(new InputStreamReader(limited, charset));
            }
            return reader;
        }
    }

    private static final class LimitedInputStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private final long declaredLength;
        private final long maxBytes;
        private long readBytes;

        private LimitedInputStream(ServletInputStream delegate, long declaredLength, long maxBytes) {
            this.delegate = delegate;
            this.declaredLength = declaredLength;
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            checkDeclaredLength();
            int b = delegate.read();
            if (b != -1) {
                count(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            checkDeclaredLength();
            int n = delegate.read(buffer, offset, length);
            if (n > 0) {
                count(n);
            }
            return n;
        }

        private void checkDeclaredLength() throws RequestBodyTooLargeException {
            if (declaredLength > maxBytes) {
                throw new RequestBodyTooLargeException(maxBytes);
            }
        }

        private void count(int n) throws RequestBodyTooLargeException {
            readBytes += n;
            if (readBytes > maxBytes) {
                throw new RequestBodyTooLargeException(maxBytes);
            }
        }

        @Override
        public boolean isFinished() {
            return delegate.isFinished();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            delegate.setReadListener(readListener);
        }

        @Override
        public int available() throws IOException {
            return delegate.available();
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }
}
