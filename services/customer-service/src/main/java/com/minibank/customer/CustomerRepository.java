package com.minibank.customer;

import java.util.Optional;
import java.util.UUID;
import java.util.Collection;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {
    @Query("select c from Customer c where c.id in :ids and (lower(c.firstName) like lower(concat('%',:term,'%')) or lower(c.lastName) like lower(concat('%',:term,'%')) or lower(c.email) like lower(concat('%',:term,'%')) or lower(c.customerNumber) like lower(concat('%',:term,'%'))) ")
    Page<Customer> searchScoped(@Param("ids") Collection<UUID> ids,@Param("term") String term,Pageable page);
    @Query("select c from Customer c where lower(c.firstName) like lower(concat('%',:term,'%')) or lower(c.lastName) like lower(concat('%',:term,'%')) or lower(c.email) like lower(concat('%',:term,'%')) or lower(c.customerNumber) like lower(concat('%',:term,'%'))")
    Page<Customer> searchAll(@Param("term") String term,Pageable page);
    Optional<Customer> findByKeycloakUserId(String keycloakUserId);
    boolean existsByKeycloakUserId(String keycloakUserId);
    boolean existsByEmail(String email);
    boolean existsByEmailAndIdNot(String email, UUID id);
}
