package com.jaasielsilva.parkingpro.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * O valor padrao de internal-proxies precisa reconhecer o nginx do Docker. Se nao reconhecer, a auditoria grava o IP do nginx
 * e o limite de tentativas de login passa a valer para todas as pessoas juntas.
 */
class ProxyConfiavelTest {

    @ParameterizedTest
    @CsvSource({"172.18.0.5,true", "172.31.255.1,true", "10.0.0.7,true", "192.168.1.1,true", "127.0.0.1,true",
            "172.32.0.1,false", "172.15.0.1,false", "11.0.0.1,false", "203.0.113.9,false", "10x0x0x7,false"})
    void soConfiaEmRedePrivada(String ip, boolean confiavel) throws Exception {
        MutablePropertySources fontes = new MutablePropertySources();
        new YamlPropertySourceLoader().load("app", new ClassPathResource("application.yml")).forEach(fontes::addLast);
        String regra = new PropertySourcesPropertyResolver(fontes).getRequiredProperty("server.tomcat.remoteip.internal-proxies");
        assertThat(Pattern.matches(regra, ip)).isEqualTo(confiavel);
    }
}
