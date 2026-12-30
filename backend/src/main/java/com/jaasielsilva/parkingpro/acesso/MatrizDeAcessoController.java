package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.acesso.MatrizDeAcesso.Acesso;
import com.jaasielsilva.parkingpro.acesso.MatrizDeAcesso.Perfil;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Matriz de acesso para consulta. A rota fica sob /admin: so ADMIN (SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin/matriz-acesso")
public class MatrizDeAcessoController {

    public record LinhaResponse(String modulo, String acao, Acesso administrador, Acesso financeiro, Acesso operador) {
    }

    public record MatrizResponse(List<Perfil> perfis, List<LinhaResponse> linhas) {
    }

    @GetMapping
    public MatrizResponse matriz() {
        return new MatrizResponse(MatrizDeAcesso.PERFIS, MatrizDeAcesso.LINHAS.stream()
                .map(l -> new LinhaResponse(l.modulo(), l.acao(), l.administrador(), l.financeiro(), l.operador())).toList());
    }
}
