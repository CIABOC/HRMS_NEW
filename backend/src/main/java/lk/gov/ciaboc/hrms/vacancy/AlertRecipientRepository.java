package lk.gov.ciaboc.hrms.vacancy;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertRecipientRepository extends JpaRepository<AlertRecipient, Long> {

    List<AlertRecipient> findAllByOrderByKindAscValueAsc();

    boolean existsByKindAndValueIgnoreCase(AlertRecipient.Kind kind, String value);
}
