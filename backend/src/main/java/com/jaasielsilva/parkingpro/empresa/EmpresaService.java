package com.jaasielsilva.parkingpro.empresa;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.vaga.StatusVaga;
import com.jaasielsilva.parkingpro.vaga.VagaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Cadastro de estacionamentos. Alteracoes sao auditadas pelo id e pelos NOMES dos campos, nunca pelos valores. */
@Service
public class EmpresaService {

    private final EmpresaRepository empresas;
    private final VagaRepository vagas;
    private final ClienteRepository clientes;
    private final AuditService audit;

    public EmpresaService(EmpresaRepository empresas, VagaRepository vagas, ClienteRepository clientes, AuditService audit) {
        this.empresas = empresas;
        this.vagas = vagas;
        this.clientes = clientes;
        this.audit = audit;
    }

    @Transactional
    public Empresa criar(String rawNome, String rawCnpj, AuthPrincipal user) {
        String nome = rawNome.trim();
        exigirNomeLivre(nome);
        Empresa e = empresas.save(new Empresa(nome, cnpj(rawCnpj, null)));
        registrar(TipoEvento.ESTACIONAMENTO_CADASTRADO, user, "estacionamento=" + e.getId());
        return e;
    }

    @Transactional
    public Empresa atualizar(Long id, String rawNome, String rawCnpj, boolean ativa, AuthPrincipal user) {
        Empresa e = empresas.findVigente(id).orElseThrow(EmpresaService::naoEncontrada);
        String nome = rawNome.trim();
        if (empresas.existsByNomeIgnoreCaseAndIdNotAndExcluidoEmIsNull(nome, id)) {
            throw nomeRepetido();
        }
        String cnpj = cnpj(rawCnpj, e.getCnpj());
        List<String> campos = new ArrayList<>();
        if (!nome.equals(e.getNome())) {
            campos.add("nome");
        }
        if (!Objects.equals(cnpj, e.getCnpj())) {
            campos.add("cnpj");
        }
        if (ativa != e.isAtiva()) {
            campos.add("ativa");
        }
        if (!campos.isEmpty()) {
            e.atualizar(nome, cnpj, ativa);
            registrar(TipoEvento.ESTACIONAMENTO_ALTERADO, user, "estacionamento=" + id + " campos=" + String.join(",", campos));
        }
        return e;
    }

    /** Exclusao logica. As vagas somem junto (ver VagaRepository) e voltam se o estacionamento for restaurado. */
    @Transactional
    public void excluir(Long id, String motivo, AuthPrincipal user) {
        Empresa e = empresas.findVigente(id).orElseThrow(EmpresaService::naoEncontrada);
        if (clientes.existsByEmpresaIdAndAtivoTrueAndExcluidoEmIsNull(id)) {
            throw BusinessException.conflict("O estacionamento tem cliente ativo. Inative, transfira ou exclua os clientes antes");
        }
        if (vagas.existsByEmpresaIdAndStatusAndExcluidoEmIsNull(id, StatusVaga.OCUPADA)) {
            throw BusinessException.conflict("O estacionamento tem vaga ocupada. Libere as vagas antes de excluir");
        }
        e.excluir(user.userId(), motivo);
        registrar(TipoEvento.ESTACIONAMENTO_EXCLUIDO, user, "estacionamento=" + id);
    }

    @Transactional
    public Empresa restaurar(Long id, AuthPrincipal user) {
        Empresa e = empresas.findById(id).orElseThrow(EmpresaService::naoEncontrada);
        if (!e.isExcluido()) {
            throw BusinessException.conflict("Este estacionamento nao esta excluido");
        }
        exigirNomeLivre(e.getNome());
        e.restaurar();
        registrar(TipoEvento.ESTACIONAMENTO_RESTAURADO, user, "estacionamento=" + id);
        return e;
    }

    private void exigirNomeLivre(String nome) {
        if (empresas.existsByNomeIgnoreCaseAndExcluidoEmIsNull(nome)) {
            throw nomeRepetido();
        }
    }

    private static BusinessException nomeRepetido() {
        return BusinessException.conflict("Ja existe uma empresa com este nome");
    }

    private static BusinessException naoEncontrada() {
        return BusinessException.notFound("Empresa nao encontrada");
    }

    /** O CNPJ ja gravado passa como esta (cadastros antigos podem ter digito errado); um novo precisa ser valido. */
    private static String cnpj(String informado, String atual) {
        String d = Documento.normalizar(informado);
        if (d.isEmpty()) {
            return null;
        }
        if (!d.equals(atual) && (d.length() != 14 || !Documento.valido(d))) {
            throw BusinessException.badRequest("CNPJ invalido: confira os numeros digitados");
        }
        return d;
    }

    private void registrar(TipoEvento tipo, AuthPrincipal user, String detalhe) {
        audit.sucesso(tipo, user.userId(), user.tenantId(), detalhe);
    }
}
