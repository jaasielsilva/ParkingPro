package com.jaasielsilva.parkingpro.cliente;

import com.jaasielsilva.parkingpro.atendimento.ConversasDoCliente;
import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mail.EmailOutbox;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.vaga.StatusVaga;
import com.jaasielsilva.parkingpro.vaga.VagaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Cadastro de mensalistas. Alteracoes sao auditadas pelo id e pelos NOMES dos campos, nunca pelos valores. */
@Service
public class ClienteService {

    public record Dados(Long empresaId, String nome, String documento, String placa, String telefone, String email,
                        BigDecimal valorMensalidade, int diaVencimento, boolean ativo) {
    }

    private final ClienteRepository clientes;
    private final EmpresaRepository empresas;
    private final MensalidadeRepository mensalidades;
    private final VagaRepository vagas;
    private final ConversasDoCliente conversas;
    private final EmailOutbox emails;
    private final AuditService audit;

    public ClienteService(ClienteRepository clientes, EmpresaRepository empresas, MensalidadeRepository mensalidades,
                          VagaRepository vagas, ConversasDoCliente conversas, EmailOutbox emails, AuditService audit) {
        this.clientes = clientes;
        this.empresas = empresas;
        this.mensalidades = mensalidades;
        this.vagas = vagas;
        this.conversas = conversas;
        this.emails = emails;
        this.audit = audit;
    }

    /** O operador nao busca por documento: por tentativas, ele descobriria os digitos que a lista mascara. */
    @Transactional(readOnly = true)
    public Page<Cliente> buscar(String busca, Long empresaId, Pageable pageable, AuthPrincipal user) {
        String documento = user.papel() == Papel.USER ? "" : Busca.documento(busca);
        return clientes.buscar(Busca.texto(busca), documento, empresaId, pageable);
    }

    /** Quantas mensalidades vencidas cada cliente tem. Quem esta em dia nao aparece no mapa. */
    @Transactional(readOnly = true)
    public Map<Long, Long> vencidasPorCliente(List<Long> ids) {
        Map<Long, Long> total = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Object[] l : mensalidades.contarVencidas(ids, Fuso.hoje())) {
                total.put((Long) l[0], (Long) l[1]);
            }
        }
        return total;
    }

    /** Ficha completa (documento e contato sem mascara): cada abertura fica registrada na auditoria. */
    @Transactional(readOnly = true)
    public Cliente abrirFicha(Long id, AuthPrincipal user) {
        Cliente c = exigir(id);
        registrar(TipoEvento.CLIENTE_DADOS_CONSULTADOS, user, "cliente=" + id);
        return c;
    }

    @Transactional(readOnly = true)
    public Cliente exigir(Long id) {
        return clientes.findById(id).orElseThrow(() -> BusinessException.notFound("Cliente nao encontrado"));
    }

    @Transactional
    public Cliente criar(Dados d, AuthPrincipal user) {
        String documento = Documento.exigirValido(d.documento());
        exigirEmpresa(d.empresaId());
        exigirDocumentoLivre(documento);
        Cliente c = new Cliente(d.empresaId(), d.nome().trim(), documento, placa(d.placa()), blankToNull(d.telefone()),
                d.valorMensalidade(), d.diaVencimento());
        c.definirEmail(blankToNull(d.email()));
        clientes.save(c);
        registrar(TipoEvento.CLIENTE_CADASTRADO, user, "cliente=" + c.getId());
        return c;
    }

    @Transactional
    public Cliente atualizar(Long id, Dados d, AuthPrincipal user) {
        Cliente c = exigir(id);
        exigirEmpresa(d.empresaId());
        String documento = Documento.normalizar(d.documento());
        // O documento atual e aceito como esta (ha cadastros antigos com digito errado); so a correcao e validada.
        boolean corrigiu = !documento.isEmpty() && !documento.equals(c.getDocumento());
        if (corrigiu) {
            Documento.exigirValido(documento);
            exigirDocumentoLivre(documento);
        }
        List<String> campos = new ArrayList<>();
        String nome = d.nome().trim();
        String placa = placa(d.placa());
        String telefone = blankToNull(d.telefone());
        String email = blankToNull(d.email());
        comparar(campos, "documento", corrigiu, false);
        comparar(campos, "empresa", c.getEmpresaId(), d.empresaId());
        comparar(campos, "nome", c.getNome(), nome);
        comparar(campos, "placa", c.getPlaca(), placa);
        comparar(campos, "telefone", c.getTelefone(), telefone);
        comparar(campos, "email", c.getEmail(), email);
        comparar(campos, "valor", 0, c.getValorMensalidade().compareTo(d.valorMensalidade()));
        comparar(campos, "vencimento", c.getDiaVencimento(), d.diaVencimento());
        comparar(campos, "ativo", c.isAtivo(), d.ativo());
        if (campos.isEmpty()) {
            return c;
        }
        c.atualizar(d.empresaId(), nome, placa, telefone, d.valorMensalidade(), d.diaVencimento(), d.ativo());
        c.definirEmail(email);
        if (corrigiu) {
            c.corrigirDocumento(documento);
        }
        registrar(TipoEvento.CLIENTE_ALTERADO, user, "cliente=" + id + " campos=" + String.join(",", campos));
        return c;
    }

    /**
     * Pedido de eliminacao (LGPD, art. 18): apaga placa, telefone, e-mail e as conversas do WhatsApp, inativa o cadastro
     * e libera a vaga. Nome e documento continuam ligados aos pagamentos pelo prazo de guarda fiscal (LGPD, art. 16, I).
     */
    @Transactional
    public Cliente eliminarContatos(Long id, AuthPrincipal user) {
        Cliente c = exigir(id);
        if (!mensalidades.findByClienteIdAndStatusOrderByCompetenciaAsc(id, StatusMensalidade.ABERTA).isEmpty()) {
            throw BusinessException.conflict("O cliente tem cobranca em aberto. Receba ou cancele antes de eliminar os dados");
        }
        conversas.apagarDoCliente(id, c.getTelefone());
        if (c.getEmail() != null) {
            emails.apagarDestinatario(user.tenantId(), c.getEmail());
        }
        c.eliminarContatos();
        vagas.findByClienteId(id).forEach(v -> v.definir(StatusVaga.LIVRE, null));
        registrar(TipoEvento.CLIENTE_CONTATOS_ELIMINADOS, user, "cliente=" + id);
        return c;
    }

    private void exigirEmpresa(Long empresaId) {
        empresas.findById(empresaId).orElseThrow(() -> BusinessException.badRequest("Empresa invalida"));
    }

    private void exigirDocumentoLivre(String documento) {
        if (clientes.existsByDocumento(documento)) {
            throw BusinessException.conflict("Ja existe um cliente com este documento");
        }
    }

    private void registrar(TipoEvento tipo, AuthPrincipal user, String detalhe) {
        audit.sucesso(tipo, user.userId(), user.tenantId(), detalhe);
    }

    private static void comparar(List<String> campos, String nome, Object antes, Object depois) {
        if (!Objects.equals(antes, depois)) {
            campos.add(nome);
        }
    }

    private static String placa(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String p = raw.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        if (p.length() < 6 || p.length() > 8) {
            throw BusinessException.badRequest("Placa invalida");
        }
        return p;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
