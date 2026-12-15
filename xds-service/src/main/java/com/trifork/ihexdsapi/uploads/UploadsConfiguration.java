package com.trifork.ihexdsapi.uploads;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.catalina.connector.Connector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.ForwardedHeaderFilter;

/**
 * Opens the uploads port. {@code xds.uploads.port} defaults to 8082 in {@code
 * application.properties}, and 0 switches the port off; the Compose file publishes it on the
 * loopback interface only.
 */
@Configuration
public class UploadsConfiguration {
    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> uploadsConnector(
            @Value("${xds.uploads.port:0}") int port) {
        return factory -> {
            if (port <= 0) return;
            var connector = new Connector("HTTP/1.1");
            connector.setPort(port);
            factory.addAdditionalConnectors(connector);
        };
    }

    @Bean
    FilterRegistrationBean<UploadsAccessFilter> uploadsAccess(
            @Value("${xds.uploads.port:0}") int port,
            @Value("${xds.uploads.allowed-hosts:localhost,127.0.0.1,[::1]}") String hosts) {
        Set<String> allowed =
                Arrays.stream(hosts.split(","))
                        .map(String::trim)
                        .filter(host -> !host.isEmpty())
                        .map(host -> host.toLowerCase(java.util.Locale.ROOT))
                        .collect(Collectors.toUnmodifiableSet());
        var registration = new FilterRegistrationBean<>(new UploadsAccessFilter(port, allowed));
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /**
     * Lets Spring see the public scheme and host when a proxy ends TLS in front of the page.
     * Without it a POST carrying {@code Origin: https://<host>} looks cross-origin to the global
     * CORS mapping ({@code CORS_ALLOWED_ORIGINS}) and is refused with 403 "Invalid CORS request".
     * It runs after {@link UploadsAccessFilter}, which checks the raw Host and Origin itself, so
     * spoofed forwarding headers cannot get a cross-site request past it.
     */
    @Bean
    FilterRegistrationBean<ForwardedHeaderFilter> uploadsForwardedHeaders() {
        var registration = new FilterRegistrationBean<>(new ForwardedHeaderFilter());
        registration.addUrlPatterns(UploadsAccessFilter.PREFIX + "/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }
}
