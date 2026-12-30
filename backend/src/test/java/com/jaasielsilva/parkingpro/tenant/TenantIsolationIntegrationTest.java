package com.jaasielsilva.parkingpro.tenant;

import com.jaasielsilva.parkingpro.IntegrationTestBase;
import com.jaasielsilva.parkingpro.empresa.Empresa;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** O isolamento no nivel do Hibernate, sem passar pela API: e o que uma troca de versao pode mudar sem quebrar a compilacao. */
@SpringBootTest
class TenantIsolationIntegrationTest extends IntegrationTestBase {

    @Autowired EmpresaRepository empresas;
    @Autowired TenantRepository tenants;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void limpar() {
        TenantContext.clear();
    }

    private long novoTenant() {
        long id = tenants.nextId();
        tenants.save(new Tenant(id, "Org " + id));
        return id;
    }

    private long novaEmpresa(long tenant) {
        TenantContext.set(tenant);
        return empresas.save(new Empresa("Centro", null)).getId();
    }

    @Test
    void insertGravaOTenantAtualEConsultasSoVeemOProprio() {
        long a = novoTenant();
        long b = novoTenant();
        long daA = novaEmpresa(a);
        long daB = novaEmpresa(b);

        assertThat(jdbc.queryForObject("SELECT tenant_id FROM empresa WHERE id = ?", Long.class, daA)).isEqualTo(a);
        TenantContext.set(a);
        assertThat(empresas.findAll()).extracting(Empresa::getId).containsExactly(daA);
        assertThat(empresas.count()).isEqualTo(1);
        assertThat(empresas.findById(daA)).isPresent();
        assertThat(empresas.findById(daB)).isEmpty();
    }

    @Test
    void semTenantNadaEVisivel() {
        long daA = novaEmpresa(novoTenant());
        TenantContext.clear();
        assertThat(empresas.findAll()).isEmpty();
        assertThat(empresas.findById(daA)).isEmpty();
    }

    /** O find direto e proibido no projeto; se alguem usar, a rede de seguranca nao pode entregar a linha de outro tenant. */
    @Test
    void findDiretoNaoEntregaLinhaDeOutroTenant() {
        long a = novoTenant();
        long daA = novaEmpresa(a);
        long daB = novaEmpresa(novoTenant());

        TenantContext.set(a);
        assertThat(em.find(Empresa.class, daA)).isNotNull();
        Empresa vazada;
        try {
            vazada = em.find(Empresa.class, daB);
        } catch (TenantViolationException e) {
            vazada = null;
        }
        assertThat(vazada).isNull();
    }
}
