package com.jaasielsilva.parkingpro.acesso;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.IntegrationTestBase;
import com.jaasielsilva.parkingpro.acesso.MatrizDeAcesso.Excecao;
import com.jaasielsilva.parkingpro.acesso.MatrizDeAcesso.Linha;
import com.jaasielsilva.parkingpro.acesso.MatrizDeAcesso.TipoExcecao;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A matriz nao pode mentir: todo endpoint esta nela (ou nas excecoes) e o papel declarado e o que o servidor aplica. */
@SpringBootTest(properties = "app.demo.enabled=true")
@AutoConfigureMockMvc
class MatrizDeAcessoIntegrationTest extends IntegrationTestBase {

    private static final String SENHA = "senha-forte-123";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UsuarioRepository usuarios;
    @Autowired TenantRepository tenants;
    @Autowired PasswordEncoder encoder;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mapeamento;

    /** Todos os endpoints do produto, "METODO /caminho" -> metodo do controller. */
    private Map<String, HandlerMethod> endpoints() {
        Map<String, HandlerMethod> todos = new TreeMap<>();
        mapeamento.getHandlerMethods().forEach((info, metodo) -> {
            if (metodo.getBeanType().getName().startsWith("com.jaasielsilva.")) {
                // Sem metodo HTTP declarado, o endpoint aceitaria qualquer um: aparece como "ANY" e fica fora da matriz.
                List<String> verbos = info.getMethodsCondition().getMethods().stream().map(Enum::name).toList();
                for (String verbo : verbos.isEmpty() ? List.of("ANY") : verbos) {
                    info.getPatternValues().forEach(p -> todos.put(verbo + " " + p, metodo));
                }
            }
        });
        return todos;
    }

    private String login(long tenant, Papel papel) throws Exception {
        String email = "m" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
        Usuario u = new Usuario(tenant, "Pessoa " + papel, email, encoder.encode(SENHA), papel);
        u.marcarEmailVerificado();
        usuarios.save(u);
        return json.readTree(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "senha", SENHA)))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("accessToken").asText();
    }

    private String token(Papel papel) throws Exception {
        long tenant = tenants.nextId();
        tenants.save(new Tenant(tenant, "Org " + tenant));
        return login(tenant, papel);
    }

    private MockHttpServletResponse chamar(String endpoint, String token) throws Exception {
        String[] p = endpoint.split(" ", 2);
        var req = request(HttpMethod.valueOf(p[0]), p[1].replaceAll("\\{[^}]+}", "999999999")).header("X-Requested-With", "teste");
        if (token != null) {
            req.header("Authorization", "Bearer " + token);
        }
        if (!p[0].equals("GET")) {
            req.contentType(MediaType.APPLICATION_JSON).content("{}");
        }
        return mvc.perform(req).andReturn().getResponse();
    }

    /**
     * O servidor barra este papel? Um 400 nao responde: o corpo e validado antes do {@code @PreAuthorize}. Nesse caso o metodo do
     * controller e chamado direto (pelo proxy de seguranca) com o papel no contexto.
     */
    private boolean barra(String endpoint, HandlerMethod metodo, Papel papel, String token) throws Exception {
        int status = chamar(endpoint, token).getStatus();
        assertThat(status).as("%s como %s", endpoint, papel).isNotEqualTo(401);
        return status == 403 || status == 400 && barraNoMetodo(metodo, papel);
    }

    private static boolean barraNoMetodo(HandlerMethod metodo, Papel papel) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teste", null,
                List.of(new SimpleGrantedAuthority("ROLE_" + papel))));
        try {
            Object[] args = Stream.of(metodo.getMethod().getParameterTypes())
                    .map(t -> t == boolean.class ? (Object) false : t == int.class ? (Object) 0 : null).toArray();
            metodo.getMethod().invoke(metodo.createWithResolvedBean().getBean(), args);
            return false;
        } catch (InvocationTargetException e) {
            return e.getCause() instanceof AccessDeniedException;
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void todoEndpointEstaNaMatrizOuNasExcecoes() {
        List<String> declarados = Stream.concat(MatrizDeAcesso.LINHAS.stream().flatMap(l -> l.endpoints().stream()),
                MatrizDeAcesso.EXCECOES.stream().map(Excecao::endpoint)).toList();
        assertThat(endpoints().keySet()).as("acrescente o endpoint a uma linha de MatrizDeAcesso (ou tire o que nao existe mais)")
                .containsExactlyInAnyOrderElementsOf(declarados);
    }

    @Test
    void oPapelDeclaradoEOQueOServidorAplica() throws Exception {
        Map<String, HandlerMethod> endpoints = endpoints();
        List<String> divergencias = new ArrayList<>();
        for (Papel papel : Papel.values()) {
            String token = token(papel);
            for (Linha linha : MatrizDeAcesso.LINHAS) {
                for (String endpoint : linha.endpoints()) {
                    boolean declarado = linha.de(papel).permitido();
                    if (barra(endpoint, endpoints.get(endpoint), papel, token) == declarado) {
                        divergencias.add(papel + (declarado ? " deveria poder: " : " NAO deveria poder: ") + endpoint);
                    }
                }
            }
        }
        assertThat(divergencias).isEmpty();
    }

    @Test
    void semLoginSoPassaOQueEstaDeclaradoComoPublico() throws Exception {
        for (Linha linha : MatrizDeAcesso.LINHAS) {
            for (String endpoint : linha.endpoints()) {
                assertThat(chamar(endpoint, null).getStatus()).as(endpoint).isEqualTo(401);
            }
        }
        for (Excecao e : MatrizDeAcesso.EXCECOES) {
            // Publico pode responder 401 por regra propria (webhook sem token); o texto abaixo e o do filtro de login.
            boolean pediuLogin = chamar(e.endpoint(), null).getContentAsString().contains("Nao autenticado");
            assertThat(pediuLogin).as(e.endpoint()).isEqualTo(e.tipo() == TipoExcecao.PROPRIA_CONTA);
        }
        for (Papel papel : Papel.values()) {
            for (Excecao e : MatrizDeAcesso.EXCECOES) {
                if (e.tipo() == TipoExcecao.PROPRIA_CONTA) {
                    // Um login por chamada: sair de todos os aparelhos derrubaria os seguintes.
                    assertThat(chamar(e.endpoint(), token(papel)).getStatus()).as(e.endpoint()).isNotIn(401, 403);
                }
            }
        }
    }

    @Test
    void aConsultaDevolvePerfisELinhasSemOsEnderecosInternos() throws Exception {
        String corpo = mvc.perform(get("/api/v1/admin/matriz-acesso").header("Authorization", "Bearer " + token(Papel.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.perfis.length()").value(3)).andExpect(jsonPath("$.perfis[0].rotulo").value("Administrador"))
                .andExpect(jsonPath("$.linhas.length()").value(MatrizDeAcesso.LINHAS.size()))
                .andExpect(jsonPath("$.linhas[0].operador.restricao").value("só a ocupação das vagas, sem valores"))
                .andReturn().getResponse().getContentAsString();
        assertThat(corpo).doesNotContain("/api/v1");
    }
}
