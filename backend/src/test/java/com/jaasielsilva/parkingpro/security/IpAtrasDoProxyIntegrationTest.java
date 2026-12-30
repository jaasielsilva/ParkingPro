package com.jaasielsilva.parkingpro.security;

import com.jaasielsilva.parkingpro.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Atras do nginx, o IP do cliente vem do X-Forwarded-For. Se o proxy deixar de ser reconhecido, todos os usuarios passam a ter o
 * mesmo IP: o limite de tentativas bloqueia todo mundo junto e a auditoria perde o IP real. So aparece com o Tomcat de verdade.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.request.header.forwarded.strategy=web-server")
class IpAtrasDoProxyIntegrationTest extends IntegrationTestBase {

    @LocalServerPort int porta;
    @Autowired JdbcTemplate jdbc;

    @Test
    void auditoriaGravaOIpInformadoPeloProxyConfiavel() throws Exception {
        String email = "proxy@teste.com";
        HttpRequest login = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + "/api/v1/auth/login"))
                .header("Content-Type", "application/json").header("X-Forwarded-For", "203.0.113.9")
                .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"" + email + "\",\"senha\":\"senha-errada-123\"}")).build();

        try (HttpClient http = HttpClient.newHttpClient()) {
            assertThat(http.send(login, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);
        }
        assertThat(jdbc.queryForObject("SELECT TOP 1 ip FROM evento_auditoria WHERE email_informado = ? ORDER BY id DESC",
                String.class, email)).isEqualTo("203.0.113.9");
    }
}
