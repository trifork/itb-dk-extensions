package com.trifork.ihexdsapi.uploads;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;

/**
 * Keeps the uploads page on its own port. The page can deprecate documents, so it is never served
 * on the application's main port, and the dedicated port serves nothing else: publishing it does
 * not expose the REST API or the GITB service. On that port a request must also carry an allowed
 * {@code Host} (against DNS rebinding) and, when it has an {@code Origin}, the same one (against
 * cross-site requests).
 */
final class UploadsAccessFilter implements Filter {
    static final String PREFIX = "/xds-uploads";
    private static final String PREFIX_DIRECTORY = PREFIX + '/';

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger(UploadsAccessFilter.class);

    private final int port;
    private final Set<String> hosts;

    UploadsAccessFilter(int port, Set<String> hosts) {
        this.port = port;
        this.hosts = hosts;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var http = (HttpServletRequest) request;
        var reply = (HttpServletResponse) response;
        String path = http.getRequestURI();
        boolean uploadsPath = PREFIX.equals(path) || path.startsWith(PREFIX_DIRECTORY);
        boolean uploadsPort = port > 0 && http.getLocalPort() == port;
        if (uploadsPort != uploadsPath) {
            reply.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        if (uploadsPort && !trusted(http)) {
            if (LOGGER.isWarnEnabled())
                LOGGER.warn(
                        "Uploads request refused: Host {} is not allowed or Origin {} does not match it",
                        shown(http.getHeader("Host")),
                        shown(http.getHeader("Origin")));
            reply.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean trusted(HttpServletRequest request) {
        String host = request.getHeader("Host");
        if (host == null || !hosts.contains(hostName(host))) return false;
        String origin = request.getHeader("Origin");
        return origin == null
                || origin.equals("http://" + host)
                || origin.equals("https://" + host);
    }

    /** A header value for the log: bounded, with control characters replaced. */
    private static String shown(String value) {
        if (value == null) return "(none)";
        String text = value.length() > 100 ? value.substring(0, 100) + "…" : value;
        return text.replaceAll("\\p{Cntrl}", "?");
    }

    static String hostName(String hostHeader) {
        String host = hostHeader.trim().toLowerCase(java.util.Locale.ROOT);
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            return end < 0 ? host : host.substring(0, end + 1);
        }
        int colon = host.indexOf(':');
        return colon < 0 ? host : host.substring(0, colon);
    }
}
