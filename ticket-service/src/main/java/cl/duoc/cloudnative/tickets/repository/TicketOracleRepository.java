package cl.duoc.cloudnative.tickets.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import cl.duoc.cloudnative.tickets.model.TicketOracleEntity;

public interface TicketOracleRepository extends JpaRepository<TicketOracleEntity, String> {
}