package lk.gov.ciaboc.hrms.person;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PersonFileVersionRepository extends JpaRepository<PersonFileVersion, Long> {

    Optional<PersonFileVersion> findFirstByPersonIdOrderByVersionNoDesc(Long personId);

    Optional<PersonFileVersion> findByPersonIdAndVersionNo(Long personId, int versionNo);

    /** Every version without its data. */
    record Info(Long id, int versionNo, PersonFileVersion.Source source, String note, String createdBy, java.time.Instant createdAt) {}

    List<Info> findByPersonIdOrderByVersionNoDesc(Long personId);

    @Query("select v.personId, max(v.versionNo) from PersonFileVersion v group by v.personId")
    List<Object[]> latestNumbers();
}
