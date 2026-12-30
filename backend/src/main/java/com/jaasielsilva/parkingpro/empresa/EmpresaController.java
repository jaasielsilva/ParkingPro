package com.jaasielsilva.parkingpro.empresa;

import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.vaga.StatusVaga;
import com.jaasielsilva.parkingpro.vaga.VagaRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Empresas (estacionamentos) do tenant. Leitura para qualquer usuario logado; escrita so para ADMIN. */
@RestController
@RequestMapping("/api/v1/empresas")
public class EmpresaController {

    public record EmpresaRequest(
            @NotBlank @Size(max = 150) String nome,
            @Size(max = 20) String cnpj,
            Boolean ativa) {
    }

    public record EmpresaResponse(Long id, String nome, String cnpj, boolean ativa, long vagas, long ocupadas,
                                  long mensalistas) {
        static EmpresaResponse of(Empresa e) {
            return new EmpresaResponse(e.getId(), e.getNome(), e.getCnpj(), e.isAtiva(), 0, 0, 0);
        }
    }

    private final EmpresaRepository empresas;
    private final VagaRepository vagas;
    private final ClienteRepository clientes;

    public EmpresaController(EmpresaRepository empresas, VagaRepository vagas, ClienteRepository clientes) {
        this.empresas = empresas;
        this.vagas = vagas;
        this.clientes = clientes;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<EmpresaResponse> listar() {
        Map<Long, Long> total = new HashMap<>();
        Map<Long, Long> ocupadas = new HashMap<>();
        for (Object[] l : vagas.contarPorEmpresaEStatus()) {
            total.merge((Long) l[0], (Long) l[2], Long::sum);
            if (l[1] == StatusVaga.OCUPADA) {
                ocupadas.put((Long) l[0], (Long) l[2]);
            }
        }
        Map<Long, Long> mensalistas = new HashMap<>();
        for (Object[] l : clientes.contarAtivosPorEmpresa()) {
            mensalistas.put((Long) l[0], (Long) l[1]);
        }
        return empresas.findAllByOrderByNomeAsc().stream().map(e -> new EmpresaResponse(e.getId(), e.getNome(), e.getCnpj(),
                e.isAtiva(), total.getOrDefault(e.getId(), 0L), ocupadas.getOrDefault(e.getId(), 0L),
                mensalistas.getOrDefault(e.getId(), 0L))).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public EmpresaResponse criar(@Valid @RequestBody EmpresaRequest req) {
        String nome = req.nome().trim();
        if (empresas.existsByNomeIgnoreCase(nome)) {
            throw BusinessException.conflict("Ja existe uma empresa com este nome");
        }
        return EmpresaResponse.of(empresas.save(new Empresa(nome, cnpj(req.cnpj(), null))));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public EmpresaResponse atualizar(@PathVariable Long id, @Valid @RequestBody EmpresaRequest req) {
        Empresa e = empresas.findById(id).orElseThrow(() -> BusinessException.notFound("Empresa nao encontrada"));
        String nome = req.nome().trim();
        if (empresas.existsByNomeIgnoreCaseAndIdNot(nome, id)) {
            throw BusinessException.conflict("Ja existe uma empresa com este nome");
        }
        e.atualizar(nome, cnpj(req.cnpj(), e.getCnpj()), req.ativa() == null || req.ativa());
        return EmpresaResponse.of(e);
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
}
