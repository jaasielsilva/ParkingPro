package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.atendimento.Telefone;
import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.auth.mfa.MfaService;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.cobranca.asaas.Ambiente;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.Acesso;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.Pix;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasFalha;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** O que as pessoas fazem com a cobranca do Asaas: emitir, ver, atualizar, cancelar e estornar. */
@Service
public class CobrancaService {

    /** O que a emissao do mes vai fazer. {@code ambiente} nulo = nenhuma conta conectada. */
    public record Previa(String competencia, Ambiente ambiente, int novas, BigDecimal total, int jaEmitidas) {
    }

    public record Painel(boolean podeEmitir, Ambiente ambiente, Cobranca cobranca) {
    }

    private record Contatos(String celular, String email) {
    }

    /** Tempo para o Asaas mostrar o estorno pedido; depois disso, sem sinal dele, o pedido e dado como perdido. */
    private static final Duration ESPERA_ESTORNO = Duration.ofHours(1);

    private final CobrancaRepository cobrancas;
    private final ContaRecebimentoRepository contas;
    private final ContaRecebimentoService contaService;
    private final ContaRecebimentoClienteRepository clientesNaConta;
    private final ClienteRepository clientes;
    private final MensalidadeRepository mensalidades;
    private final SincronizadorCobranca sincronizador;
    private final CobrancaWorker worker;
    private final AsaasClient asaas;
    private final MfaService mfa;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public CobrancaService(CobrancaRepository cobrancas, ContaRecebimentoRepository contas, ContaRecebimentoService contaService,
                           ContaRecebimentoClienteRepository clientesNaConta, ClienteRepository clientes, MensalidadeRepository mensalidades,
                           SincronizadorCobranca sincronizador, CobrancaWorker worker, AsaasClient asaas, MfaService mfa,
                           AuditService audit, PlatformTransactionManager tm) {
        this.cobrancas = cobrancas;
        this.contas = contas;
        this.contaService = contaService;
        this.clientesNaConta = clientesNaConta;
        this.clientes = clientes;
        this.mensalidades = mensalidades;
        this.sincronizador = sincronizador;
        this.worker = worker;
        this.asaas = asaas;
        this.mfa = mfa;
        this.audit = audit;
        this.tx = new TransactionTemplate(tm);
    }

    public Painel painel(Long mensalidadeId) {
        Mensalidade m = exigirMensalidade(mensalidadeId);
        Optional<Cobranca> ultima = cobrancas.findFirstByMensalidadeIdOrderByIdDesc(mensalidadeId);
        Optional<ContaRecebimento> conta = contaPronta();
        boolean podeEmitir = conta.filter(c -> c.atende(m.getEmpresaId())).isPresent() && m.getStatus() == StatusMensalidade.ABERTA
                && !cobrancas.existsByMensalidadeIdAndStatusIn(mensalidadeId, StatusCobranca.VIVAS);
        Ambiente ambiente = ultima.flatMap(c -> contas.findById(c.getContaId())).or(() -> conta)
                .map(ContaRecebimento::getAmbiente).orElse(null);
        return new Painel(podeEmitir, ambiente, ultima.orElse(null));
    }

    public Cobranca emitir(Long mensalidadeId, AuthPrincipal user) {
        Cobranca c = tx.execute(s -> {
            ContaRecebimento conta = contaService.exigirConectada();
            Mensalidade m = exigirMensalidade(mensalidadeId);
            if (m.getStatus() != StatusMensalidade.ABERTA) {
                throw BusinessException.conflict("Só mensalidade em aberto pode ser cobrada pelo Asaas");
            }
            if (!conta.atende(m.getEmpresaId())) {
                throw BusinessException.conflict("A conta do Asaas está ligada a outro estacionamento");
            }
            if (cobrancas.existsByMensalidadeIdAndStatusIn(mensalidadeId, StatusCobranca.VIVAS)) {
                throw BusinessException.conflict("Esta mensalidade já tem uma cobrança no Asaas");
            }
            Cobranca nova = cobrancas.saveAndFlush(new Cobranca(conta, m, user.userId()));
            registrar(TipoEvento.COBRANCA_EMITIDA, user, "cobranca=" + nova.getId() + " mensalidade=" + mensalidadeId);
            return nova;
        });
        worker.acordar();
        return c;
    }

    public Previa previa(YearMonth mes) {
        Optional<ContaRecebimento> conta = contaPronta();
        if (conta.isEmpty()) {
            return new Previa(mes.toString(), null, 0, BigDecimal.ZERO, 0);
        }
        return tx.execute(s -> {
            List<Mensalidade> novas = aEmitir(mes, conta.get());
            return new Previa(mes.toString(), conta.get().getAmbiente(), novas.size(),
                    novas.stream().map(Mensalidade::getValor).reduce(BigDecimal.ZERO, BigDecimal::add), comCobranca(mes).size());
        });
    }

    /** Emite para todas as mensalidades em aberto do mes que ainda nao tem cobranca. Repetir nao duplica. */
    public int emitirMes(YearMonth mes, AuthPrincipal user) {
        Integer total = tx.execute(s -> {
            ContaRecebimento conta = contaService.exigirConectada();
            List<Mensalidade> novas = aEmitir(mes, conta);
            novas.forEach(m -> cobrancas.save(new Cobranca(conta, m, user.userId())));
            registrar(TipoEvento.COBRANCA_EMITIDA, user, "competencia=" + mes + " cobrancas=" + novas.size());
            return novas.size();
        });
        worker.acordar();
        return total == null ? 0 : total;
    }

    /** Pix copia e cola e QR Code. Nada fica guardado: vem do Asaas na hora. */
    public Pix pix(Long id) {
        Cobranca c = exigir(id);
        if (c.getStatus() != StatusCobranca.ABERTA) {
            throw BusinessException.conflict("Esta cobrança não está aberta para pagamento");
        }
        return asaas.pix(acesso(c), c.getAsaasId());
    }

    public Cobranca atualizar(Long id) {
        exigir(id);
        sincronizador.sincronizar(id, null);
        return exigir(id);
    }

    public Cobranca tentarDeNovo(Long id, AuthPrincipal user) {
        tx.executeWithoutResult(s -> {
            contaService.exigirConectada();
            exigir(id).tentarDeNovo();
            registrar(TipoEvento.COBRANCA_EMITIDA, user, "cobranca=" + id + " nova tentativa");
        });
        worker.acordar();
        return exigir(id);
    }

    /** Cancela so a cobranca do Asaas; a mensalidade continua em aberto. */
    public Cobranca cancelar(Long id, AuthPrincipal user) {
        tx.executeWithoutResult(s -> {
            Cobranca c = exigir(id);
            if (!StatusCobranca.A_PAGAR.contains(c.getStatus()) || c.getStatus() == StatusCobranca.ENCERRANDO) {
                throw BusinessException.conflict("Esta cobrança não pode mais ser cancelada");
            }
            c.encerrar(Cobranca.Encerramento.CANCELAR);
            registrar(TipoEvento.COBRANCA_CANCELADA, user, "cobranca=" + id + " mensalidade=" + c.getMensalidadeId());
        });
        worker.acordar();
        return exigir(id);
    }

    /**
     * Estorno total. A situacao muda antes da chamada: dois pedidos simultaneos nao viram dois estornos. Se o Asaas recusar, uma
     * nova consulta devolve a situacao real.
     */
    public Cobranca estornar(Long id, String motivo, String codigoMfa, AuthPrincipal user) {
        Cobranca antes = exigir(id);
        antes.exigirEstornavel();
        Contatos contatos = contatosParaEstorno(antes); // antes do codigo: cada codigo vale uma vez
        mfa.exigirCodigo(user.userId(), codigoMfa);
        if (contatos != null) {
            enviarContatos(antes, contatos, user);
        }
        Cobranca c = tx.execute(s -> {
            Cobranca x = exigir(id);
            x.estornar(motivo.trim(), Instant.now().plus(ESPERA_ESTORNO));
            registrar(TipoEvento.COBRANCA_ESTORNO, user, "cobranca=" + id + " mensalidade=" + x.getMensalidadeId());
            return x;
        });
        Acesso acesso = acesso(c);
        try {
            if ("BOLETO".equals(c.getForma())) {
                String link = asaas.estornarBoleto(acesso, c.getAsaasId());
                tx.executeWithoutResult(s -> exigir(id).definirLinkEstorno(link));
            } else {
                asaas.estornar(acesso, c.getAsaasId());
            }
        } catch (AsaasFalha f) {
            if (f.getTipo() != AsaasFalha.Tipo.INDISPONIVEL) {
                sincronizador.sincronizar(id, SincronizadorCobranca.ESTORNO_NEGADO);
                throw f;
            }
            // Sem resposta nao da para saber se valeu: fica "estornando" e a conferencia periodica descobre.
        }
        return exigir(id);
    }

    /**
     * No boleto, o Asaas so aceita o estorno de cliente com celular e e-mail. Vao so nesse momento, para compartilhar o minimo.
     * No ambiente de testes nao sai dado real: nulo, e a tela explica como preencher o cliente de teste no painel do Asaas.
     */
    private Contatos contatosParaEstorno(Cobranca c) {
        if (!"BOLETO".equals(c.getForma()) || contas.findById(c.getContaId()).orElseThrow().getAmbiente() == Ambiente.SANDBOX) {
            return null;
        }
        Cliente cliente = clientes.findById(c.getClienteId()).orElseThrow();
        String celular = Telefone.celular(cliente.getTelefone());
        String email = cliente.getEmail();
        if (celular == null || email == null) {
            String falta = celular != null ? "o e-mail" : email != null ? "um celular com DDD" : "um celular com DDD e o e-mail";
            throw BusinessException.conflict("Para estornar um boleto, o Asaas exige celular e e-mail de quem pagou. Preencha " + falta
                    + " no cadastro do cliente e tente de novo");
        }
        return new Contatos(celular, email);
    }

    private void enviarContatos(Cobranca c, Contatos contatos, AuthPrincipal user) {
        String noAsaas = clientesNaConta.findByContaIdAndClienteId(c.getContaId(), c.getClienteId())
                .orElseThrow(() -> BusinessException.conflict("O cadastro deste cliente não foi encontrado no Asaas")).getAsaasId();
        asaas.contatos(acesso(c), noAsaas, contatos.celular(), contatos.email());
        tx.executeWithoutResult(s -> registrar(TipoEvento.COBRANCA_ESTORNO, user,
                "cobranca=" + c.getId() + " enviados ao Asaas: telefone, email"));
    }

    private List<Mensalidade> aEmitir(YearMonth mes, ContaRecebimento conta) {
        Set<Long> com = comCobranca(mes);
        return mensalidades.findByCompetenciaOrderByVencimentoAscIdAsc(mes.atDay(1)).stream()
                .filter(m -> m.getStatus() == StatusMensalidade.ABERTA && conta.atende(m.getEmpresaId()) && !com.contains(m.getId()))
                .toList();
    }

    private Set<Long> comCobranca(YearMonth mes) {
        return new HashSet<>(cobrancas.mensalidadesComCobranca(mes.atDay(1), StatusCobranca.VIVAS));
    }

    private Optional<ContaRecebimento> contaPronta() {
        return contaService.disponivel() ? contas.emUso().filter(c -> c.getSituacao() == SituacaoConta.CONECTADA) : Optional.empty();
    }

    /** Conta em que a cobranca foi criada. Desconectada ou com chave recusada, nada pode ser feito com ela. */
    private Acesso acesso(Cobranca c) {
        ContaRecebimento conta = contaService.exigirConectada();
        if (!conta.getId().equals(c.getContaId())) {
            throw BusinessException.conflict("Esta cobrança é de uma conta do Asaas que foi desconectada");
        }
        return contaService.acesso(conta);
    }

    private Cobranca exigir(Long id) {
        return cobrancas.findById(id).orElseThrow(() -> BusinessException.notFound("Cobrança não encontrada"));
    }

    private Mensalidade exigirMensalidade(Long id) {
        return mensalidades.findById(id).orElseThrow(() -> BusinessException.notFound("Mensalidade nao encontrada"));
    }

    private void registrar(TipoEvento tipo, AuthPrincipal user, String detalhe) {
        audit.sucesso(tipo, user.userId(), user.tenantId(), detalhe);
    }
}
