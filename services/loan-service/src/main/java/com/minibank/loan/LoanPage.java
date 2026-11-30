package com.minibank.loan;

import java.util.List;
import org.springframework.data.domain.Page;
public record LoanPage<T>(List<T> items,int page,int size,long totalElements,int totalPages) {
    public LoanPage { items=List.copyOf(items); }
    static <T> LoanPage<T> from(Page<T> page) { return new LoanPage<>(page.getContent(),page.getNumber(),page.getSize(),page.getTotalElements(),page.getTotalPages()); }
}
