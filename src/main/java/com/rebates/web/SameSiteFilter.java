package com.rebates.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/** Stops other websites open in the same browser from changing data here. Browsers send this header themselves. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class SameSiteFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String site = request.getHeader("Sec-Fetch-Site");
        boolean reading = Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod());
        if (reading || site == null || site.equals("same-origin") || site.equals("none")) {
            chain.doFilter(request, response);
        } else {
            response.sendError(403);
        }
    }
}
