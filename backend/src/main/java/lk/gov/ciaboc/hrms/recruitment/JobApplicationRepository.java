package lk.gov.ciaboc.hrms.recruitment;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface JobApplicationRepository extends JpaRepository<JobApplication, Long> {

    List<JobApplication> findByAdvertIdOrderById(Long advertId);

    boolean existsByAdvertIdAndNic(Long advertId, String nic);

    interface Count {
        Long getAdvertId();
        long getTotal();
        long getFresh();
    }

    @Query("""
            select a.advertId as advertId, count(a) as total,
                   sum(case when a.status = :fresh then 1 else 0 end) as fresh
            from JobApplication a group by a.advertId""")
    List<Count> counts(JobApplication.Status fresh);
}
