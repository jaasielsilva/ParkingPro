package com.jaasielsilva.parkingpro.dashboard;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.user.Papel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    /** Painel do mes (yyyy-MM; padrao: mes atual). O operador ve so a ocupacao das vagas. */
    @GetMapping
    public DashboardService.Dashboard painel(@RequestParam(required = false) String mes,
                                             @AuthenticationPrincipal AuthPrincipal user) {
        return service.montar(Fuso.mes(mes), user.papel() != Papel.USER);
    }
}
