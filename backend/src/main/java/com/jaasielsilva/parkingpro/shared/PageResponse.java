package com.jaasielsilva.parkingpro.shared;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;

/** Formato unico das listagens paginadas. A ordenacao fica na consulta: o cliente so escolhe pagina e tamanho. */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static final int MAX_SIZE = 200;

    /** Limita o que vem da URL: pagina negativa vira 0 e o tamanho fica entre 1 e {@link #MAX_SIZE}. */
    public static Pageable pageable(int page, int size) {
        return PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), MAX_SIZE));
    }

    /** Monta a resposta com o conteudo ja convertido em DTO (entidades nunca saem pela API). */
    public static <T> PageResponse<T> of(Page<?> origem, List<T> content) {
        return new PageResponse<>(content, origem.getNumber(), origem.getSize(), origem.getTotalElements(),
                origem.getTotalPages());
    }
}
