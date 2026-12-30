package com.jaasielsilva.parkingpro.vaga;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Regras das vagas: criacao em lote, ocupacao e exclusao logica. Toda mudanca fica na auditoria. */
@Service
public class VagaService {

    private final VagaRepository vagas;
    private final EmpresaRepository empresas;
    private final ClienteRepository clientes;
    private final AuditService audit;

    public VagaService(VagaRepository vagas, EmpresaRepository empresas, ClienteRepository clientes, AuditService audit) {
        this.vagas = vagas;
        this.empresas = empresas;
        this.clientes = clientes;
        this.audit = audit;
    }

    /** Cria vagas V001, V002... continuando a numeracao existente do estacionamento. */
    @Transactional
    public void gerar(Long empresaId, int quantidade, AuthPrincipal user) {
        empresas.findVigente(empresaId).orElseThrow(() -> BusinessException.badRequest("Empresa invalida"));
        long existentes = vagas.countByEmpresaId(empresaId);
        List<Vaga> novas = new ArrayList<>();
        for (int i = 1; i <= quantidade; i++) {
            novas.add(new Vaga(empresaId, String.format("V%03d", existentes + i)));
        }
        vagas.saveAll(novas);
        registrar(TipoEvento.VAGAS_GERADAS, user, "estacionamento=" + empresaId + " quantidade=" + quantidade);
    }

    @Transactional
    public Vaga alterarStatus(Long id, StatusVaga status, Long clienteId, AuthPrincipal user) {
        Vaga v = vigente(id);
        if (clienteId != null) {
            clientes.findVigente(clienteId).filter(c -> c.isAtivo() && c.getEmpresaId().equals(v.getEmpresaId()))
                    .orElseThrow(() -> BusinessException.badRequest("Escolha um cliente ativo deste estacionamento"));
        }
        StatusVaga antes = v.getStatus();
        Long clienteAntes = v.getClienteId();
        v.definir(status, clienteId);
        if (antes != v.getStatus() || !Objects.equals(clienteAntes, v.getClienteId())) {
            registrar(TipoEvento.VAGA_ALTERADA, user, "vaga=" + id + " de=" + antes + " para=" + v.getStatus()
                    + (clienteAntes == null ? "" : " clienteAnterior=" + clienteAntes)
                    + (v.getClienteId() == null ? "" : " cliente=" + v.getClienteId()));
        }
        return v;
    }

    @Transactional
    public void excluir(Long id, String motivo, AuthPrincipal user) {
        Vaga v = vigente(id);
        if (v.getStatus() == StatusVaga.OCUPADA) {
            throw BusinessException.conflict("A vaga esta ocupada. Libere a vaga antes de excluir");
        }
        // Uma reserva nao sobrevive a exclusao: se a vaga voltar, volta livre.
        v.definir(StatusVaga.LIVRE, null);
        v.excluir(user.userId(), motivo);
        registrar(TipoEvento.VAGA_EXCLUIDA, user, "vaga=" + id);
    }

    @Transactional
    public Vaga restaurar(Long id, AuthPrincipal user) {
        Vaga v = vagas.findById(id).orElseThrow(VagaService::naoEncontrada);
        if (!v.isExcluido()) {
            throw BusinessException.conflict("Esta vaga nao esta excluida");
        }
        if (empresas.findVigente(v.getEmpresaId()).isEmpty()) {
            throw BusinessException.conflict("O estacionamento desta vaga esta excluido. Restaure o estacionamento antes");
        }
        if (vagas.existsByEmpresaIdAndCodigoAndExcluidoEmIsNull(v.getEmpresaId(), v.getCodigo())) {
            throw BusinessException.conflict("Ja existe outra vaga com este codigo");
        }
        v.restaurar();
        registrar(TipoEvento.VAGA_RESTAURADA, user, "vaga=" + id);
        return v;
    }

    /** Vaga de estacionamento excluido tambem nao existe para quem opera. */
    private Vaga vigente(Long id) {
        return vagas.findVigente(id).filter(v -> empresas.findVigente(v.getEmpresaId()).isPresent())
                .orElseThrow(VagaService::naoEncontrada);
    }

    private static BusinessException naoEncontrada() {
        return BusinessException.notFound("Vaga nao encontrada");
    }

    private void registrar(TipoEvento tipo, AuthPrincipal user, String detalhe) {
        audit.sucesso(tipo, user.userId(), user.tenantId(), detalhe);
    }
}
