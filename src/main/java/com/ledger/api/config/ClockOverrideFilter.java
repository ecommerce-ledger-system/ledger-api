package com.ledger.api.config;

import com.ledger.api.common.time.OverridableClock;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * 데모 데이터 전용: {@value #HEADER} 헤더가 있으면 그 요청을 처리하는 동안 현재 시각을 헤더 값으로 둔다.
 *
 * <p>backend 가 과거 날짜의 데모 데이터를 만들 때, 원장의 기록 시각(recordedAt)도 그 시각이 되도록 보낸다.
 * 한 JVM 이던 때 {@link OverridableClock} 이 하던 일을 서비스 사이로 넘긴 것이다.
 * app.demo-data.enabled=true 일 때만 등록되므로 운영에서는 헤더를 무시한다.
 */
@Component
@ConditionalOnProperty(name = "app.demo-data.enabled", havingValue = "true")
public class ClockOverrideFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Clock-Override";

    private final OverridableClock clock;

    public ClockOverrideFilter(OverridableClock clock) {
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String value = request.getHeader(HEADER);
        Instant instant = parse(value);
        if (instant == null) {
            chain.doFilter(request, response);
            return;
        }
        try {
            clock.at(instant, () -> {
                try {
                    chain.doFilter(request, response);
                    return null;
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                } catch (ServletException e) {
                    throw new IllegalStateException(e);
                }
            });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        } catch (IllegalStateException e) {
            if (e.getCause() instanceof ServletException servletException) {
                throw servletException;
            }
            throw e;
        }
    }

    private static Instant parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
