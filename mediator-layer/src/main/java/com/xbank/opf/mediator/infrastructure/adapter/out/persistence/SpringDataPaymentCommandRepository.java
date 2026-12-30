package com.xbank.opf.mediator.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

interface SpringDataPaymentCommandRepository extends JpaRepository<PaymentCommandJpaEntity, String> {

    Optional<PaymentCommandJpaEntity> findByIdempotencyKey(String idempotencyKey);
}
