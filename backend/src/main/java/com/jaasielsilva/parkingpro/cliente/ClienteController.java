package com.jaasielsilva.parkingpro.cliente;

import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.shared.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Locale;

/** Clientes mensalistas. A empresa informada precisa ser do mesmo tenant (o repositorio ja filtra). */
@RestController
@RequestMapping("/api/v1/clientes")
public class ClienteController {

    public record ClienteRequest(
            @NotNull Long empresaId,
            @NotBlank @Size(max = 150) String nome,
            @NotBlank String documento,
            @Size(max = 8) String placa,
            @Size(max = 20) String telefone,
            @NotNull @DecimalMin("0.01") @DecimalMax("9999999.99") BigDecimal valorMensalidade,
            @NotNull @Min(1) @Max(28) Integer diaVencimento,
            Boolean ativo,
            @Email(message = "E-mail invalido") @Size(max = 254) String email) {
    }

    public record ClienteResponse(Long id, Long empresaId, String nome, String documento, String placa,
                                  String telefone, BigDecimal valorMensalidade, int diaVencimento, boolean ativo,
                                  String email) {
        static ClienteResponse of(Cliente c) {
            return new ClienteResponse(c.getId(), c.getEmpresaId(), c.getNome(), c.getDocumento(), c.getPlaca(),
                    c.getTelefone(), c.getValorMensalidade(), c.getDiaVencimento(), c.isAtivo(), c.getEmail());
        }
    }

    private final ClienteRepository clientes;
    private final EmpresaRepository empresas;

    public ClienteController(ClienteRepository clientes, EmpresaRepository empresas) {
        this.clientes = clientes;
        this.empresas = empresas;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public PageResponse<ClienteResponse> listar(@RequestParam(defaultValue = "") String busca,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        String q = busca.trim().toLowerCase(Locale.ROOT);
        // So trata como documento o que parece um: "ABC1234" (placa) nao pode casar com CPF que tenha "1234".
        String digitos = q.matches("[0-9./ -]+") ? Fuso.digitos(q) : "";
        var pagina = clientes.buscar(q.isEmpty() ? "" : "%" + escapar(q) + "%",
                digitos.isEmpty() ? "" : "%" + digitos + "%", PageResponse.pageable(page, size));
        return PageResponse.of(pagina, pagina.map(ClienteResponse::of).getContent());
    }

    /** Evita que %, _ e [ digitados na busca virem curingas do LIKE. */
    private static String escapar(String s) {
        return s.replace("!", "!!").replace("%", "!%").replace("_", "!_").replace("[", "![");
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public ClienteResponse criar(@Valid @RequestBody ClienteRequest req) {
        String documento = documento(req.documento());
        exigirEmpresa(req.empresaId());
        if (clientes.existsByDocumento(documento)) {
            throw BusinessException.conflict("Ja existe um cliente com este documento");
        }
        Cliente c = new Cliente(req.empresaId(), req.nome().trim(), documento, placa(req.placa()),
                blankToNull(req.telefone()), req.valorMensalidade(), req.diaVencimento());
        c.definirEmail(blankToNull(req.email()));
        return ClienteResponse.of(clientes.save(c));
    }

    @PutMapping("/{id}")
    @Transactional
    public ClienteResponse atualizar(@PathVariable Long id, @Valid @RequestBody ClienteRequest req) {
        Cliente c = clientes.findById(id).orElseThrow(() -> BusinessException.notFound("Cliente nao encontrado"));
        exigirEmpresa(req.empresaId());
        c.atualizar(req.empresaId(), req.nome().trim(), placa(req.placa()), blankToNull(req.telefone()),
                req.valorMensalidade(), req.diaVencimento(), req.ativo() == null || req.ativo());
        c.definirEmail(blankToNull(req.email()));
        return ClienteResponse.of(c);
    }

    private void exigirEmpresa(Long empresaId) {
        empresas.findById(empresaId).orElseThrow(() -> BusinessException.badRequest("Empresa invalida"));
    }

    static String documento(String raw) {
        String d = Fuso.digitos(raw);
        if (d.length() != 11 && d.length() != 14) {
            throw BusinessException.badRequest("Documento deve ser um CPF (11 digitos) ou CNPJ (14 digitos)");
        }
        return d;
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
