package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PolicyVersionRepository extends JpaRepository<PolicyVersion, Long> {
    java.util.List<PolicyVersion> findAllByOrderByVersionNoDesc();

    java.util.Optional<PolicyVersion> findByStatus(PolicyVersion.Status status);
}
