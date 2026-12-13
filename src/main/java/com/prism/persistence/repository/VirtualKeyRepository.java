
package com.prism.persistence.repository;

import com.prism.persistence.entity.VirtualKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface VirtualKeyRepository extends JpaRepository<VirtualKey, UUID> {

    Optional<VirtualKey> findByKeyHash(String keyHash);

    Optional<VirtualKey> findByKeyHashAndActiveTrue(String keyHash);    /*Imagine a customer has a virtual key that Prism has disabled. Even if that key exists in PostgreSQL, Prism must reject it.This method lets us search for a matching key only when active = true. */
}
