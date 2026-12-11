package dev.sariiev.posswitch.switching;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {

    Optional<Transaction> findByTerminalIdAndTerminalStan(String terminalId, String terminalStan);

    List<Transaction> findTop50ByStatusOrderByCreatedAtAsc(TransactionStatus status);

    List<Transaction> findAllByOrderByCreatedAtDesc();
}
