package com.groupvm.inventory.resource;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ReadListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.ByteArrayInputStream;
import java.io.IOException;

final class AdminJsonBodyLimitFilter extends OncePerRequestFilter {
    private static final int MAX_BYTES = 64 * 1024;
    private final ObjectMapper mapper;

    AdminJsonBodyLimitFilter(ObjectMapper mapper) { this.mapper = mapper; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean adminWrite = request.getRequestURI().startsWith("/api/v1/admin/stock/")
                && ("PUT".equals(request.getMethod()) || "POST".equals(request.getMethod()));
        if (!adminWrite) {
            chain.doFilter(request, response);
            return;
        }
        MediaType contentType;
        try {
            contentType = request.getContentType() == null ? MediaType.APPLICATION_OCTET_STREAM
                    : MediaType.parseMediaType(request.getContentType());
        } catch (InvalidMediaTypeException invalid) {
            InventorySecurity.writeProblem(request, response, mapper, HttpStatus.BAD_REQUEST);
            return;
        }
        if (!"application".equals(contentType.getType())
                || !("json".equals(contentType.getSubtype()) || contentType.getSubtype().endsWith("+json"))) {
            chain.doFilter(request, response);
            return;
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (body.length > MAX_BYTES) {
            InventorySecurity.writeProblem(request, response, mapper, HttpStatus.PAYLOAD_TOO_LARGE);
            return;
        }
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override public int getContentLength() { return body.length; }
            @Override public long getContentLengthLong() { return body.length; }
            @Override public ServletInputStream getInputStream() {
                var input = new ByteArrayInputStream(body);
                return new ServletInputStream() {
                    @Override public boolean isFinished() { return input.available() == 0; }
                    @Override public boolean isReady() { return true; }
                    @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
                    @Override public int read() { return input.read(); }
                };
            }
        }, response);
    }
}
