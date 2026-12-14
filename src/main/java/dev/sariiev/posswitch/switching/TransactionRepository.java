package dev.sariiev.posswitch.switching;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TransactionRepository extends JpaRepository<Transaction, UUID> {

    Optional<Transaction> findByTerminalIdAndTerminalStan(String terminalId, String terminalStan);

    List<Transaction> findTop50ByStatusOrderByCreatedAtAsc(TransactionStatus status);

    List<Transaction> findTop50ByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(TransactionStatus status, Instant createdBefore);

    List<Transaction> findAllByOrderByCreatedAtDesc();
}
