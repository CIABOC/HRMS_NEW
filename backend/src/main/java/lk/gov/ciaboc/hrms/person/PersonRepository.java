package lk.gov.ciaboc.hrms.person;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PersonRepository extends JpaRepository<Person, Long> {

    @Query(value = "select nextval('person_no_seq')", nativeQuery = true)
    long nextNumber();

    Optional<Person> findByNicNoIgnoreCase(String nicNo);
}
